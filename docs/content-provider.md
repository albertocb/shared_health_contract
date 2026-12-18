# El ContentProvider, explicado técnicamente

Este documento explica cómo funciona la "ventanilla" entre EarnBurn y Pollo y Arroz, de la capa de Android hacia arriba, y por qué está hecha así.

## 1. Qué es un ContentProvider

En Android cada app corre en su propio proceso Linux, con su propio UID, y sus archivos (incluida su base de datos SQLite) solo los puede leer ese UID. Ninguna app puede abrir el archivo `.db` de otra.

Un `ContentProvider` es un componente que una app declara en su `AndroidManifest.xml`. Expone una interfaz parecida a una tabla (`query`, `insert`, `update`, `delete`, `getType`) en una dirección de tipo `content://<authority>/<ruta>`. La **authority** es un nombre único en todo el teléfono; aquí usamos `<paquete>.sharedhealth`:

- `content://com.albertocb.earnburn.sharedhealth/training_days`
- `content://com.albertocb.polloyarroz.sharedhealth/daily_intake`

Cuando la app B llama a `contentResolver.query(uri, ...)`:

1. El `ContentResolver` de B pide al sistema (el `ActivityManagerService`) el provider registrado para esa authority.
2. Si el proceso de A no está vivo, Android **lo arranca** (sin interfaz, sin abrir la app) y crea el provider (`onCreate`).
3. La llamada viaja por **Binder**, el IPC de Android. Dentro de `query()` en A, `Binder.getCallingUid()` dice qué UID llama: así sabemos quién es B.
4. A responde con un `Cursor` (filas y columnas). Para un `MatrixCursor` el contenido se copia a una `CursorWindow` en memoria compartida que B lee.

Es el mismo mecanismo de los contactos del sistema (`ContactsContract`), el calendario o la galería (`MediaStore`).

## 2. Cómo lo usamos aquí

```
 EarnBurn (JS)                                   Pollo y Arroz (JS)
   │ publish('training_days', filas)                │ read('earnburn','training_days',{from,to})
   ▼                                                ▼
 SharedHealthContractModule (Kotlin)            SharedHealthContractModule (Kotlin)
   │ valida contra el contrato                      │ contentResolver.query(content://com.albertocb.earnburn.sharedhealth/training_days?from=..&to=..)
   ▼                                                │
 SnapshotStore: shared_health_contract.db  ◀── SharedHealthProvider.query()  ◀── Binder ──┘
   (base propia de la librería)                 │ 1. ¿quién llama? (CallerVerifier)
                                                │ 2. lee el snapshot y arma un MatrixCursor
                                                │ 3. setNotificationUri para que puedan observar
```

### Snapshot en vez de leer la base de la app

El provider **no lee la base de datos de la app** (las tablas de Drizzle). Lee una base pequeña y propia de la librería, `shared_health_contract.db`, donde el JavaScript de la app **publica** cada dataset completo con `publish()`.

Por qué:

- **La app puede estar cerrada.** Cuando Android despierta el proceso solo para el provider, el motor de JavaScript no arranca. El provider tiene que responder con Kotlin puro, sin la lógica de la app (temporadas, objetivos, horarios), que vive en TypeScript.
- **Desacopla el esquema.** EarnBurn puede cambiar sus tablas y migraciones sin romper a Pollo y Arroz: lo que se promete es el contrato, no el esquema interno.
- **Es barato.** Son decenas de filas.

El coste es que los datos son tan frescos como la última publicación. Por eso cada app publica una **ventana** completa (por ejemplo, `training_days` de hace 7 días a 28 días vista) cada vez que cambia algo relevante y al arrancar. Con `readMeta()` la otra app ve `updatedAt` de cada dataset y puede saber si son viejos.

`publish()` sustituye todas las filas del dataset en una transacción y después llama a `contentResolver.notifyChange(uri)`, que avisa a quien esté observando.

### Rutas

| URI | Devuelve |
|---|---|
| `content://<paquete>.sharedhealth/meta` | Una fila por dataset publicado: `dataset`, `contract_version`, `updated_at` (ms), `row_count`, `provider_contract_version` |
| `content://<paquete>.sharedhealth/<dataset>?from=YYYY-MM-DD&to=YYYY-MM-DD` | Las filas del dataset, con las columnas del contrato. `from`/`to` son opcionales e inclusivos y filtran por la columna de fecha |

Además, el `Cursor` lleva en `extras` la clave `contract_version`. El lector la compara con la suya y si no coincide devuelve `incompatible` en vez de interpretar mal los datos.

Tipos en el cursor: `text`, `date`, `time` y `enum` van como `TEXT`; `integer` como `INTEGER`; `real` como `REAL`; `boolean` como `INTEGER` 0/1. El cliente lo convierte de vuelta a `boolean` y `number`.

`insert`, `update` y `delete` lanzan `UnsupportedOperationException`: **solo lectura**. Cada app solo escribe sus propios datos.

## 3. Seguridad: quién puede entrar

### Lo que se pensó al principio: permiso de firma

La forma clásica es declarar un permiso propio con `android:protectionLevel="signature"` y ponerlo como `android:readPermission` del provider. Android solo concede ese permiso a apps **firmadas con el mismo certificado** que la app que lo declara.

**Problema detectado:** EarnBurn y Pollo y Arroz están firmadas con claves distintas (`~/.android-keys/earnburn-release.jks` y `~/.android-keys/polloyarroz-release.jks`). Comprobado en los APK de `dist/`:

| App | Certificado (SHA-256) |
|---|---|
| EarnBurn 1.0.11 | `bc8c9a06…6eee08` (CN=EarnBurn) |
| Pollo y Arroz 0.4.1 | `333d8e26…40d779` (CN=Pollo y Arroz) |

Con `signature` puro no se verían. Unificar las claves obligaría a **desinstalar** una de las dos (Android no deja actualizar una app con otra firma) y perder sus datos locales, o a montar una rotación de clave con APK Signature Scheme v3. No se ha tocado la firma de ninguna app.

### Lo que se ha hecho: verificación del llamador en código

El provider está `exported="true"` sin `readPermission`, y en **cada** `query()`:

1. `Binder.getCallingUid()` → `PackageManager.getPackagesForUid(uid)` da el paquete que llama.
2. Ese paquete tiene que ser una de las apps del contrato (`contract.json → apps`).
3. Y tiene que estar firmado con un certificado de confianza: se calcula el SHA-256 de su certificado (`GET_SIGNING_CERTIFICATES`, con historial de rotación en Android 9+) y se compara con la lista.

Si no, `SecurityException`, que el cliente traduce a `status: 'denied'`. La decisión se guarda en caché por UID.

La comprobación del certificado es lo que importa: cualquiera puede instalar una app que se llame `com.albertocb.polloyarroz`, pero nadie más tiene la clave.

**Certificados de confianza** = los dos del contrato + **el propio de la app** (así, dos builds de debug firmadas con la misma `debug.keystore` también se hablan) + los que se pasen al config plugin en `trustedCertsSha256`.

Es equivalente a lo que hace Android con `protectionLevel="signature|knownSigner"` + `knownCerts` (Android 12+), pero:

- Funciona en cualquier versión de Android, no solo 12+.
- No depende del **orden de instalación**. Con permisos personalizados, si la app que *usa* el permiso se instala antes que la que lo *declara*, Android no se lo concede hasta reinstalarla. Con la verificación en código eso no pasa.

### Visibilidad de paquetes (Android 11+)

Desde Android 11 una app no "ve" a las demás salvo que lo declare. El config plugin añade a cada app:

```xml
<queries>
  <package android:name="com.albertocb.polloyarroz" />
  <provider android:authorities="com.albertocb.polloyarroz.sharedhealth" />
</queries>
```

El provider no necesita declarar nada para ver a quien le llama: Android hace visible automáticamente a la app que inicia la interacción.

## 4. Enterarse de los cambios: ContentObserver

`watch('earnburn', 'training_days', cb)` registra un `ContentObserver` sobre la URI del dataset en un hilo propio. Cuando EarnBurn publica, su `notifyChange` llega al sistema (`ContentService`), que avisa a los observadores registrados aunque estén en otra app. El módulo emite el evento `onDatasetChange` a JavaScript.

Solo funciona mientras la app que observa está viva. Por eso lo normal es: leer al abrir la app o al volver a primer plano, y usar `watch` solo para refrescar en pantalla.

Si la otra app no está instalada, Android no deja registrar el observador; `watch` devuelve `null` y conviene reintentarlo más tarde.

## 5. Health Connect, la otra mitad

Lo estándar (peso, % de grasa, masa magra, altura, sesiones de entreno, calorías activas, nutrición, hidratación) va por **Health Connect**, no por este provider. Así lo aprovechan también otras apps, como una báscula inteligente. La tabla de quién escribe y quién lee cada registro está en `contract/contract.json → healthConnect` y en [contract.md](contract.md). Cada app usa para ello [`react-native-health-connect`](https://github.com/matinzd/react-native-health-connect), cuyo plugin de Expo viene incluido desde la v4.

Health Connect no tiene medidas de perímetro (cintura, brazo…). Si alguna app las empieza a registrar, irán al provider como un dataset nuevo.

## 6. Límites conocidos

- **Frescura:** el snapshot es tan nuevo como la última publicación.
- **Un solo usuario de Android:** los providers no cruzan perfiles de trabajo ni usuarios secundarios.
- **Sin iOS:** en iOS no hay ContentProvider. La API de JS devuelve `status: 'unavailable'` y no rompe. El equivalente sería un App Group compartido, si algún día hace falta.
