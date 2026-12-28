# El contrato de datos (versión 1)

La fuente de verdad es [`contract/contract.json`](../contract/contract.json). Este documento lo explica; si no coinciden, manda el JSON.

## Las apps

| id | Paquete | Authority del provider | Certificado de firma (SHA-256) |
|---|---|---|---|
| `earnburn` | `com.albertocb.earnburn` | `com.albertocb.earnburn.sharedhealth` | `bc8c9a06211ef5a3288d0586be3961ac3154c754c72be8164735869c576eee08` |
| `polloyarroz` | `com.albertocb.polloyarroz` | `com.albertocb.polloyarroz.sharedhealth` | `333d8e26468b560e29d88affa61a3f7c85df8b941c61f02492de790c3740d779` |

Los certificados son públicos (van dentro de cada APK), no son secretos. Si alguna app cambia de clave, hay que actualizar su digest aquí y publicar una versión nueva de la librería en las dos apps.

## Reglas generales

- **Cada dataset tiene un dueño.** Solo el dueño lo publica (`publish` lanza `ERR_NOT_OWNER` si no). La otra app solo lo lee.
- **Fechas** en `YYYY-MM-DD` y **horas** en `HH:mm`, siempre en **hora local** del teléfono. Usa `localDate()` y `addDays()` de la librería.
- **Nombres** en `snake_case` y en inglés, como el resto de datos guardados de las dos apps. Las descripciones del JSON también van en inglés; esta documentación, en español.
- **`null`** significa "no se sabe" o "no aplica", nunca cero.
- **Se publica una ventana completa**, no cambios sueltos: `publish` sustituye todo el dataset.

## Datasets de EarnBurn

### `training_days`
Una fila por día, desde hace 7 días hasta 28 días vista. Clave y fecha: `date`.

| Columna | Tipo | Null | Significado |
|---|---|---|---|
| `date` | date | no | Día |
| `is_training_day` | boolean | no | Hay sesión planificada o hecha |
| `planned_start_time` | time | sí | Hora prevista (de Mi horario) |
| `session_name` | text | sí | Nombre del día del plan, p. ej. "Torso A" |
| `block_focus` | `hypertrophy` \| `high_rep` \| `strength` \| `peaking` | sí | Enfoque del bloque (mesociclo) |
| `is_deload` | boolean | no | Semana de descarga |
| `block_week` | integer ≥ 1 | sí | Semana dentro del bloque |
| `season_week` | integer ≥ 1 | sí | Semana dentro de la temporada |
| `status` | `planned` \| `completed` \| `partial` \| `skipped` \| `rest` | no | `rest` si no hay sesión |
| `estimated_duration_min` | integer ≥ 0 | sí | Duración prevista o real |
| `estimated_kcal` | integer ≥ 0 | sí | Gasto estimado de la sesión. Estimación, no medida |

Uso en Pollo y Arroz: más carbohidratos los días de entreno, comida pre y post según `planned_start_time`, algo menos en `is_deload`.

### `discomfort`
Molestias de los últimos 28 días. Clave: `id`. Fecha: `date`.

| Columna | Tipo | Null | Significado |
|---|---|---|---|
| `id` | text | no | Id estable del registro |
| `date` | date | no | Día |
| `region` | text | no | Zona, como la nombra EarnBurn (p. ej. `elbow`) |
| `side` | `left` \| `right` | sí | Lado |
| `score` | integer 1–10 | sí | Puntuación |
| `intensity` | `mild` \| `moderate` \| `severe` | sí | Banda de la puntuación |
| `trend` | `better` \| `same` \| `worse` | sí | Frente al registro anterior |

Uso en Pollo y Arroz: ninguno por ahora. **No sugerir colágeno ni otro suplemento por una molestia** (decisión de Alberto, 2026-12-21): no hay evidencia sólida para tendones ni articulaciones.

## Datasets de Pollo y Arroz

### `daily_intake`
Los últimos 28 días y hoy. Clave y fecha: `date`.

| Columna | Tipo | Null | Significado |
|---|---|---|---|
| `date` | date | no | Día |
| `kcal`, `protein_g`, `carbs_g`, `fat_g` | real ≥ 0 | no | Lo comido ese día (hasta ahora, si es hoy) |
| `kcal_target`, `protein_target_g`, `carbs_target_g`, `fat_target_g` | real ≥ 0 | sí | Objetivos del día |
| `water_ml`, `caffeine_mg` | real ≥ 0 | sí | Total del día, si se registran |
| `creatine_g` | real ≥ 0 | sí | Creatina monohidrato del día, si se registra |
| `collagen_g` | real ≥ 0 | sí | Colágeno del día, si se registra. Es solo un registro: ninguna app lo sugiere |
| `vitamin_c_mg`, `vitamin_d_ug` | real ≥ 0 | sí | De suplementos, no de la comida, si se registran |
| `is_complete` | boolean | no | Día cerrado (`false` para hoy mientras se registra) |

Se comparten los totales del día, sin la hora de cada toma (decisión de Alberto, 2026-12-21). `null` es «no se registró», no cero.

Uso en EarnBurn: mostrar los totales del día, y avisar o no proponer subir peso si se entrena con un déficit grande o sin llegar a la proteína.

### `nutrition_goal`
Una sola fila, `id = 'current'`.

| Columna | Tipo | Null | Significado |
|---|---|---|---|
| `id` | text | no | Siempre `current` |
| `phase` | `bulk` \| `maintain` \| `cut` | no | Volumen, mantenimiento, definición |
| `rate_pct_per_week` | real | sí | Cambio semanal de peso en %, con signo |
| `since_date` | date | sí | Desde cuándo |

Uso en EarnBurn: en `cut` es normal estancarse en fuerza; no tratarlo como un problema de progresión.

### `profile`
Una sola fila, `id = 'current'`. Datos que se configuran una vez.

| Columna | Tipo | Null |
|---|---|---|
| `id` | text (`current`) | no |
| `sex` | `male` \| `female` | sí |
| `birth_date` | date | sí |
| `height_cm` | real 50–260 | sí |
| `activity` | `sedentary` \| `light` \| `moderate` \| `high` \| `very_high` | sí |

## Por Health Connect (no por el provider)

| Registro | Escribe | Lee |
|---|---|---|
| `Weight` | las dos | las dos |
| `BodyFat` | EarnBurn | EarnBurn |
| `LeanBodyMass` | Pollo y Arroz | las dos |
| `Height` | Pollo y Arroz | EarnBurn |
| `ExerciseSession` | EarnBurn | Pollo y Arroz |
| `ActiveCaloriesBurned` | EarnBurn | Pollo y Arroz |
| `Nutrition` | Pollo y Arroz | — |
| `Hydration` | Pollo y Arroz | — |

Hoy solo se usan `Weight` y `BodyFat`. El resto de la tabla está previsto, pero ninguna app lo escribe ni lo lee todavía. La masa magra no hace falta: se calcula con el peso y el % de grasa. Pollo y Arroz comparte solo el peso, no la grasa corporal (decisión de Alberto, 2026-12-25).

Una báscula inteligente que escriba en Health Connect también alimenta el peso en las dos apps y la grasa en EarnBurn.

## Cómo cambiar el contrato

`contractVersion` es un número entero que **solo sube con cambios incompatibles**.

**Compatibles (no suben la versión):**
- Añadir un dataset nuevo.
- Añadir una columna `nullable: true` a un dataset.
- Añadir un valor a un enum **solo si** los lectores toleran valores desconocidos (revisarlo en las dos apps antes).

Una app antigua ignora las columnas que no conoce. Una app nueva que lee de una antigua recibe `null` en las columnas que la antigua no envía, y `unknown_dataset` en los datasets que no conoce.

**Incompatibles (suben `contractVersion`):**
- Quitar o renombrar una columna o dataset, cambiar su tipo, hacerla obligatoria, quitar un valor de un enum o cambiar el significado de un dato.

Con versiones distintas, la lectura devuelve `incompatible` y no se interpreta nada: hay que actualizar las dos apps.

**Pasos:**
1. Editar `contract/contract.json` (en un dataset nuevo, `since` = versión actual).
2. `npm run generate` para regenerar `src/generated/contract.ts` y `Contract.kt`.
3. `npm test`.
4. Actualizar este documento.
5. Subir la versión de `package.json`, y actualizar la librería en las dos apps.
