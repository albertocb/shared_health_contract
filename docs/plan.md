# Plan y estado

Documento para retomar el trabajo desde cero (otra persona u otro hilo de Claude). Empieza por aquí.

## Contexto

Alberto tiene dos apps Android propias, en el mismo móvil, instaladas por APK (fuera de Play Store):

| App | Repo | Carpeta local | Expo | Paquete |
|---|---|---|---|---|
| EarnBurn (entreno: hipertrofia, fuerza, periodización) | `albertocb/EarnBurn_project` | `~/Dev/EarnBurn_project` | SDK 54, RN 0.81 | `com.albertocb.earnburn` |
| Pollo y Arroz (nutrición) | `albertocb/pollo-y-arroz` | `~/Dev/Pollo-Y-Arroz` | SDK 58, RN 0.88 | `com.albertocb.polloyarroz` |

Objetivo: que compartan datos. EarnBurn sabe cuánto y cuándo entrenas; Pollo y Arroz sabe cuánto comes.

## Decisiones tomadas

1. **Dos canales.** Health Connect para lo estándar (peso, % de grasa, masa magra, altura, sesiones, calorías, nutrición). Un ContentProvider propio para lo que Health Connect no cubre (día de entreno, hora, fase de la temporada, molestias, ingesta frente a objetivos, objetivo nutricional, perfil).
2. **Proyecto aparte** para el contrato y la librería: este repo (`albertocb/shared_health_contract`). Cada app lo instala como dependencia.
3. **Snapshot publicado desde JS** en una base propia de la librería, en vez de leer la base de la app. Ver [content-provider.md §2](content-provider.md#2-cómo-lo-usamos-aquí).
4. **Verificación del llamador en código** (paquete del contrato + certificado de confianza) en vez de un permiso `signature`, porque las dos apps tienen claves distintas. No se ha tocado la firma de ninguna app. Ver [content-provider.md §3](content-provider.md#3-seguridad-quién-puede-entrar).
5. **Solo Android.** En iOS la API devuelve `unavailable`.
6. **Solo los totales del día** de agua, cafeína y suplementos, sin la hora de cada toma. El colágeno se registra, pero ninguna app lo sugiere (Alberto, 2026-12-21). Ver [contract.md](contract.md#daily_intake).
7. **Las molestias no se comparten** (Alberto, 2026-12-22): Pollo y Arroz no las usa para nada. El dataset `discomfort` sigue en el contrato, pero nadie lo publica.
8. **Pollo y Arroz comparte solo el peso, no la grasa corporal** (Alberto, 2026-12-25). La grasa por Health Connect la lee y escribe solo EarnBurn.

## Qué hay en el repo

```
contract/contract.json        Fuente de verdad del contrato
scripts/generate.mjs          Genera los tipos TS y la especificación Kotlin desde el JSON
scripts/turno.sh              Turno para compilar cuando hay varias apps en el mismo ordenador
src/                          API de JavaScript (publish, read, readMeta, watch, validateRows, fechas)
src/generated/contract.ts     Generado
android/…/SharedHealthProvider.kt        El ContentProvider (solo lectura)
android/…/SharedHealthContractModule.kt  Módulo Expo (puente JS ↔ Kotlin)
android/…/SnapshotStore.kt               Base propia + validación de filas
android/…/CallerVerifier.kt, Signatures.kt, Config.kt   Quién puede leer
android/…/generated/Contract.kt          Generado
plugin/withSharedHealthContract.js       Config plugin: <provider>, <queries>, certificados extra
tests/                        node --test: contrato, validación, plugin
.github/workflows/pruebas.yml  Pasa las pruebas en GitHub con cada cambio
scripts/privacidad.py, .githooks/, .github/workflows/privacidad.yml
                              Frenan datos privados al confirmar, al subir y en GitHub
docs/                         Este plan, el contrato y la explicación técnica
```

## Estado

Revisado el 2026-12-28 contra la rama principal de los tres repos. Últimas versiones a esa fecha: EarnBurn v1.5.0 y Pollo y Arroz v0.10.1.

| Dato | Lo envía | Lo recibe |
|---|---|---|
| `daily_intake` | Pollo y Arroz, desde v0.5.1 | EarnBurn, desde v1.1.0 |
| `training_days` | EarnBurn, desde v1.2.0 | **Pendiente** en Pollo y Arroz |
| Peso (Health Connect) | EarnBurn, desde v1.3.0, y Pollo y Arroz, desde v0.10.0 | Las dos, desde esas mismas versiones |
| % de grasa (Health Connect) | EarnBurn, desde v1.3.0 | EarnBurn, desde v1.3.0 (de una báscula u otra app). Pollo y Arroz no lo usa (decisión 8) |
| `nutrition_goal`, `profile` | **Pendiente** en Pollo y Arroz | **Pendiente** en EarnBurn |
| `discomfort` | No se comparte (decisión 7) | No se comparte |

**Librería**

- [x] Contrato v1 (5 datasets + tabla de Health Connect).
- [x] Librería: módulo Kotlin, provider, cliente TS, config plugin.
- [x] Tests de Node (contrato, validación, plugin). Tipos comprobados con `tsc` contra Expo 54 y 58.
- [x] El Kotlin compila dentro de una copia de EarnBurn (Expo 54) con JDK 17.
- [x] Versión 0.2.0: creatina, colágeno y vitaminas C y D en `daily_intake`. El contrato sigue en la versión 1.
- [x] Pruebas automáticas: GitHub Actions pasa `npm test` en cada PR y en cada cambio de `main` (`.github/workflows/pruebas.yml`). No compila el Kotlin ni comprueba los tipos; eso sigue siendo a mano.
- [x] Control de privacidad, copiado de Pollo y Arroz: busca claves y datos personales al confirmar, al subir y en cada PR. Hay que activarlo una vez en cada clon (ver `CLAUDE.md`).

**De Pollo y Arroz a EarnBurn**

- [x] Pollo y Arroz publica `daily_intake` desde su v0.5.1 ([PR 22](https://github.com/albertocb/pollo-y-arroz/pull/22)). Se activa en Perfil, viene apagado y, al quitarlo, se borra lo compartido.
- [x] EarnBurn lee `daily_intake` desde su v1.1.0 y muestra una tarjeta con los totales de hoy ([PR 30](https://github.com/albertocb/EarnBurn_project/pull/30)).
- [ ] Pollo y Arroz publica `nutrition_goal` y `profile`, y EarnBurn los lee.
- [ ] EarnBurn usa `daily_intake` para algo más que mostrarlo: avisar, o no proponer subir peso, con un déficit grande o poca proteína.

**De EarnBurn a Pollo y Arroz**

- [x] EarnBurn publica `training_days` desde su v1.2.0 ([PR 31](https://github.com/albertocb/EarnBurn_project/pull/31)). Se activa en Perfil, viene apagado y, al quitarlo, se borra lo compartido. Reglas en su [docs/training-days-sharing.md](https://github.com/albertocb/EarnBurn_project/blob/master/docs/training-days-sharing.md).
- [ ] Pollo y Arroz lee `training_days`. Desde su v0.8.0 ya reparte las calorías entre días de entreno y de descanso, pero los días se marcan a mano. Al leerlos, lo marcado a mano manda y no se usa `estimated_kcal`; está decidido en su [docs/PRODUCTO.md](https://github.com/albertocb/pollo-y-arroz/blob/main/docs/PRODUCTO.md), sin fecha.

**Health Connect**

- [x] EarnBurn lee y escribe el peso y el % de grasa desde su v1.3.0 ([PR 33](https://github.com/albertocb/EarnBurn_project/pull/33)), con `react-native-health-connect` 5.x. Se activa en Perfil y viene apagado. Reglas en su [docs/body-sharing.md](https://github.com/albertocb/EarnBurn_project/blob/master/docs/body-sharing.md).
- [x] Pollo y Arroz lee y escribe el peso desde su v0.10.0 ([PR 37](https://github.com/albertocb/pollo-y-arroz/pull/37)), solo el peso (decisión 8). Se activa en Perfil y viene apagado. Reglas en su [docs/PRODUCTO.md](https://github.com/albertocb/pollo-y-arroz/blob/main/docs/PRODUCTO.md). Con los dos interruptores activados, el peso se apunta una sola vez, en cualquiera de las dos.
- [x] Corregida aquí la tabla de Health Connect (`contract/contract.json` y [contract.md](contract.md#por-health-connect-no-por-el-provider)): el peso lo escriben las dos apps y la grasa, solo EarnBurn.
- [ ] El resto de la tabla (altura, sesiones, calorías activas, nutrición, hidratación): ninguna app lo usa todavía. La masa magra tampoco se comparte, porque se calcula con el peso y el % de grasa.

**Las dos apps juntas**

- [x] Prueba en el móvil: compartir datos entre las dos funciona como se esperaba, sin nada anormal (Alberto, 2026-12-25; no consta con qué versiones).
- [ ] Probar el peso compartido (Pollo y Arroz v0.10.0 o posterior y EarnBurn v1.3.0 o posterior, con el interruptor activado en las dos): apuntarlo en una y ver que llega a la otra. La prueba anterior es de antes de la v0.10.0, y no consta otra.
- [ ] Repetirla cuando Pollo y Arroz lea `training_days`.

La integración de cada app se hace en su propio repo, no en este.

## Cómo integrar en una app

1. Instalar la librería. No está en npm; el repo es público, así que se instala por git, sin credenciales:
   ```bash
   npm install github:albertocb/shared_health_contract#v0.2.0
   ```
   (o `npm install ../shared_health_contract` mientras se desarrolla en local). Las dos apps la tienen hoy fijada por commit, `#3409e0f7945169aba4084a274a9e5ef90975deb1`, que es el mismo código que `v0.2.0`.
2. Añadir el plugin en `app.json`:
   ```json
   "plugins": [ "shared-health-contract" ]
   ```
   El plugin falla si `android.package` no está en el contrato. Si la app tiene builds de prueba con otro paquete, hay que envolverlo, como hace Pollo y Arroz en `plugins/withEarnBurnSharing.js`.
3. `npx expo prebuild` (o el flujo de build habitual: `scripts/release.sh`). El plugin añade el `<provider>` y las `<queries>`.
4. Publicar los datasets propios al arrancar y cada vez que cambien:
   ```ts
   import { publish, addDays, localDate } from 'shared-health-contract';
   await publish('training_days', rowsFromPlan(addDays(-7), addDays(28)));
   ```
5. Leer los de la otra app donde haga falta:
   ```ts
   import { read, localDate } from 'shared-health-contract';
   const res = await read('earnburn', 'training_days', { from: localDate(), to: localDate() });
   if (res.status === 'ok') { /* res.rows[0].is_training_day … */ }
   ```
   `read` nunca lanza: revisar `status` (`not_installed`, `denied`, `incompatible`, …).
6. Opcional: `watch('earnburn', 'training_days', refetch)` para refrescar en pantalla.

### Dónde se calcula cada dato (para los hilos de integración)

**EarnBurn**
- `training_days` (hecho): las filas se calculan en `src/training/trainingDays.ts` y se publican desde `src/services/trainingDaysService.ts`. Se publica al arrancar, al cambiar el plan, el horario, el idioma o el perfil, al guardar o saltar una sesión, y al abrir la app o salir de ella. Sin «Mi horario» activado, los días futuros no llevan fila: no se sabe si son de descanso.
- Peso y % de grasa por Health Connect (hecho): `src/services/healthConnect.ts` y `src/services/bodySharingService.ts`.
- `discomfort`: no se publica (decisión 7).

**Pollo y Arroz**
- `daily_intake` (hecho): las filas se calculan en `src/repositories/sharing.ts` y se publican desde `src/sharing/earnBurn.ts`. Solo van los días con algo registrado, y los objetivos solo van en la fila de hoy, porque la app no guarda los de días anteriores. Se publica al arrancar, tras cada cambio en la base de datos y al salir de la app o volver a ella.
- Peso por Health Connect (hecho): `src/sharing/healthConnect.ts` y `src/sharing/weight.ts`.
- `nutrition_goal` (sin hacer): de `profile.phase` y `profile.rate_pct_per_week`.
- `profile` (sin hacer): de la tabla `profile` (sexo, fecha de nacimiento, altura, actividad).

## Desarrollo de la librería

```bash
npm run generate        # tras editar contract/contract.json
npm test                # comprueba lo generado y corre los tests
```

Comprobar que el Kotlin compila sin tocar las apps: copiar una app a una carpeta temporal (sin `node_modules`, enlazándolo), poner la librería en `modules/shared-health-contract` (Expo autolinka esa carpeta) y lanzar con JDK 17 desde la carpeta `android/` de la copia:

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ~/Dev/shared_health_contract/scripts/turno.sh --app shared-health-contract compilar -- ./gradlew :shared-health-contract:compileDebugKotlin --no-daemon
```

`scripts/turno.sh` reparte el ordenador entre las apps que se desarrollan en él: espera a que no haya otra compilación y queden 6 GB de memoria disponible, ejecuta la orden y devuelve el turno al terminar. Es una copia exacta del que usan las apps, así que un cambio va en todas a la vez. No forma parte del paquete que instalan las apps.

Con JDK 27 (el de sistema) Gradle falla al leer la versión: hay que usar el 17, igual que `scripts/release.sh` de las apps.

Las builds de debug se firman con la `debug.keystore`, que no está en el contrato. Si las dos apps de debug usan la misma, se reconocen solas (la librería confía en el certificado propio). Si no, pasar el digest al plugin:

```json
["shared-health-contract", { "trustedCertsSha256": ["<sha256 de la debug.keystore>"] }]
```

## Ideas para después

- Medidas corporales como dataset nuevo. EarnBurn ya las registra desde su v1.4.0 (cuello, hombros, pecho, cintura, cadera, brazos, antebrazos, muslos y gemelos), pero no las comparte. Health Connect no las tiene.
- Sueño y energía/estrés del día, para ajustar el RIR.
