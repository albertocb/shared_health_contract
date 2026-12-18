# Shared Health Contract

Librería compartida por EarnBurn (`~/Dev/EarnBurn_project`) y Pollo y Arroz (`~/Dev/Pollo-Y-Arroz`). Antes de cambiar nada, lee `docs/plan.md`.

- La fuente de verdad es `contract/contract.json`. Tras editarlo: `npm run generate` y `npm test`. No edites a mano `src/generated/` ni `android/.../generated/`.
- Ver `docs/contract.md` para qué cambios son compatibles y cuáles suben `contractVersion`.
- No cambies la firma (keystores) de ninguna app sin preguntar: desinstalar una app pierde sus datos.
- Gradle necesita JDK 17 (`JAVA_HOME=/usr/lib/jvm/java-17-openjdk`); el de sistema (27) falla. Hay otros proyectos compilando en esta máquina: mira `free -h` antes de una build pesada.
- Responde a Alberto en español.
