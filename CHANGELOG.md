# Changelog

## 0.2.0 — 2026-12-21

- `daily_intake` añade `creatine_g`, `collagen_g`, `vitamin_c_mg` y `vitamin_d_ug`, todas opcionales. El contrato sigue en la versión 1: una app con la 0.1.0 las ignora.
- `discomfort` ya no propone sugerir colágeno por molestias.

## 0.1.0 — 2026-12-18

- Contrato v1: `training_days`, `discomfort` (EarnBurn); `daily_intake`, `nutrition_goal`, `profile` (Pollo y Arroz); tabla de registros de Health Connect.
- Módulo Expo con ContentProvider de solo lectura, verificación del llamador por paquete y certificado, snapshot propio, observadores de cambios.
- API de JS: `publish`, `read`, `readMeta`, `watch`, `clearPublished`, `isAppInstalled`, `validateRows`, `localDate`, `addDays`.
- Config plugin: `<provider>`, `<queries>`, certificados extra.
