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

## Qué hay en el repo

```
contract/contract.json        Fuente de verdad del contrato
scripts/generate.mjs          Genera los tipos TS y la especificación Kotlin desde el JSON
src/                          API de JavaScript (publish, read, readMeta, watch, validateRows, fechas)
src/generated/contract.ts     Generado
android/…/SharedHealthProvider.kt        El ContentProvider (solo lectura)
android/…/SharedHealthContractModule.kt  Módulo Expo (puente JS ↔ Kotlin)
android/…/SnapshotStore.kt               Base propia + validación de filas
android/…/CallerVerifier.kt, Signatures.kt, Config.kt   Quién puede leer
android/…/generated/Contract.kt          Generado
plugin/withSharedHealthContract.js       Config plugin: <provider>, <queries>, certificados extra
tests/                        node --test: contrato, validación, plugin
docs/                         Este plan, el contrato y la explicación técnica
```

## Estado

Revisado el 2026-12-22 contra la rama principal de los tres repos.

**Librería**

- [x] Contrato v1 (5 datasets + tabla de Health Connect).
- [x] Librería: módulo Kotlin, provider, cliente TS, config plugin.
- [x] Tests de Node (contrato, validación, plugin). Tipos comprobados con `tsc` contra Expo 54 y 58.
- [x] El Kotlin compila dentro de una copia de EarnBurn (Expo 54) con JDK 17.
- [x] Versión 0.2.0: creatina, colágeno y vitaminas C y D en `daily_intake`. El contrato sigue en la versión 1.
- [ ] CI en GitHub Actions (`npm test`).

**De Pollo y Arroz a EarnBurn**

- [x] Pollo y Arroz publica `daily_intake` desde su v0.5.1 ([PR 22](https://github.com/albertocb/pollo-y-arroz/pull/22)). Se activa en Perfil, viene apagado y, al quitarlo, se borra lo compartido.
- [x] EarnBurn lee `daily_intake` y muestra una tarjeta con los totales de hoy ([PR 30](https://github.com/albertocb/EarnBurn_project/pull/30)). Está en `master`, pero todavía en ninguna versión: la última etiqueta, v1.0.11, es anterior.
- [ ] Publicar una versión de EarnBurn que incluya la tarjeta.
- [ ] Pollo y Arroz publica `nutrition_goal` y `profile`, y EarnBurn los lee.
- [ ] EarnBurn usa `daily_intake` para algo más que mostrarlo: avisar, o no proponer subir peso, con un déficit grande o poca proteína.

**De EarnBurn a Pollo y Arroz**

- [ ] EarnBurn publica `training_days` y `discomfort`.
- [ ] Pollo y Arroz lee `training_days` (más carbohidratos los días de entreno, comidas según la hora). `discomfort` no tiene uso allí por ahora.

**Las dos apps**

- [ ] Prueba de punta a punta en el móvil con las dos apps (no consta que se haya hecho).
- [ ] Health Connect en cada app (`react-native-health-connect`).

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

**EarnBurn** (sin hacer)
- `training_days`: del plan de la temporada (`src/training/season.ts`, mesociclos, `workout_day_status`) y de Mi horario para la hora. `block_focus` sale de `Focus` (`Hypertrophy` → `hypertrophy`, `HighRep` → `high_rep`, `Strength` → `strength`, `Peaking` → `peaking`).
- `discomfort`: de la tabla `discomfort_reports` (`region`, `side`, `score`, `intensity`, `trend`), con la fecha de su sesión.
- Publicar al arrancar, al terminar o saltar una sesión, al cambiar el plan o el horario, y al registrar una molestia.

**Pollo y Arroz**
- `daily_intake` (hecho): las filas se calculan en `src/repositories/sharing.ts` y se publican desde `src/sharing/earnBurn.ts`. Solo van los días con algo registrado, y los objetivos solo van en la fila de hoy, porque la app no guarda los de días anteriores. Se publica al arrancar, tras cada cambio en la base de datos y al salir de la app o volver a ella.
- `nutrition_goal` (sin hacer): de `profile.phase` y `profile.rate_pct_per_week`.
- `profile` (sin hacer): de la tabla `profile` (sexo, fecha de nacimiento, altura, actividad).

## Desarrollo de la librería

```bash
npm run generate        # tras editar contract/contract.json
npm test                # comprueba lo generado y corre los tests
```

Comprobar que el Kotlin compila sin tocar las apps: copiar una app a una carpeta temporal (sin `node_modules`, enlazándolo), poner la librería en `modules/shared-health-contract` (Expo autolinka esa carpeta) y lanzar con JDK 17:

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :shared-health-contract:compileDebugKotlin
```

Con JDK 27 (el de sistema) Gradle falla al leer la versión: hay que usar el 17, igual que `scripts/release.sh` de las apps.

Las builds de debug se firman con la `debug.keystore`, que no está en el contrato. Si las dos apps de debug usan la misma, se reconocen solas (la librería confía en el certificado propio). Si no, pasar el digest al plugin:

```json
["shared-health-contract", { "trustedCertsSha256": ["<sha256 de la debug.keystore>"] }]
```

## Ideas para después

- Medidas corporales (cintura, brazo, muslo, pecho) como dataset nuevo cuando alguna app las registre. Health Connect no las tiene.
- Sueño y energía/estrés del día, para ajustar el RIR.
- Interruptor en EarnBurn para activar o desactivar el compartir, cuando publique algo (`clearPublished()` al desactivarlo). Pollo y Arroz ya lo tiene en Perfil.
