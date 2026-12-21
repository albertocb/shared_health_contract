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

- [x] Contrato v1 (5 datasets + tabla de Health Connect).
- [x] Librería: módulo Kotlin, provider, cliente TS, config plugin.
- [x] Tests de Node (contrato, validación, plugin). Tipos comprobados con `tsc` contra Expo 54 y 58.
- [x] El Kotlin compila dentro de una copia de EarnBurn (Expo 54) con JDK 17.
- [ ] **Integración en EarnBurn** (hilo aparte, en el repo de EarnBurn).
- [ ] **Integración en Pollo y Arroz** (hilo aparte, en su repo).
- [ ] Prueba de punta a punta en el móvil con las dos apps.
- [ ] Health Connect en cada app (`react-native-health-connect`).
- [ ] CI en GitHub Actions (`npm test`).

## Cómo integrar en una app

1. Instalar la librería. Con el repo privado en GitHub, lo más sencillo es por git:
   ```bash
   npm install github:albertocb/shared_health_contract#v0.2.0
   ```
   (o `npm install ../shared_health_contract` mientras se desarrolla en local).
2. Añadir el plugin en `app.json`:
   ```json
   "plugins": [ "shared-health-contract" ]
   ```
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
- `training_days`: del plan de la temporada (`src/training/season.ts`, mesociclos, `workout_day_status`) y de Mi horario para la hora. `block_focus` sale de `Focus` (`Hypertrophy` → `hypertrophy`, `HighRep` → `high_rep`, `Strength` → `strength`, `Peaking` → `peaking`).
- `discomfort`: de la tabla `discomfort_reports` (`region`, `side`, `score`, `intensity`, `trend`), con la fecha de su sesión.
- Publicar al arrancar, al terminar o saltar una sesión, al cambiar el plan o el horario, y al registrar una molestia.

**Pollo y Arroz**
- `daily_intake`: agua, cafeína y suplementos, de la tabla `intakes`, sumados por día (`intakesForDate` + `sumAmounts`, desde la v0.5.0); el resto, de los registros de comidas y los objetivos derivados del perfil (`src/domain/targets`).
- `nutrition_goal`: de `profile.phase` y `profile.rate_pct_per_week`.
- `profile`: de la tabla `profile` (sexo, fecha de nacimiento, altura, actividad).
- Publicar al arrancar, al registrar o borrar una comida y al cambiar el perfil o la fase.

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
- Pantalla en cada app para activar o desactivar el compartir (`clearPublished()` al desactivarlo).
