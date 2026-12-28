# Shared Health Contract

Librería compartida por EarnBurn (`~/Dev/EarnBurn_project`) y Pollo y Arroz (`~/Dev/Pollo-Y-Arroz`). Antes de cambiar nada, lee `docs/plan.md`.

- La fuente de verdad es `contract/contract.json`. Tras editarlo: `npm run generate` y `npm test`. No edites a mano `src/generated/` ni `android/.../generated/`.
- Ver `docs/contract.md` para qué cambios son compatibles y cuáles suben `contractVersion`.
- No cambies la firma (keystores) de ninguna app sin preguntar: desinstalar una app pierde sus datos.
- Gradle necesita JDK 17 (`JAVA_HOME=/usr/lib/jvm/java-17-openjdk`); el de sistema (27) falla.
- Hay otros proyectos compilando en esta máquina. Compila y abre emuladores siempre con `scripts/turno.sh --app shared-health-contract`, que espera a que quepan (orden completa en `docs/plan.md`, «Desarrollo de la librería»). Sin argumentos dice qué hay en marcha.
  - Puede esperar hasta una hora: lánzalo en segundo plano. Sale con 75 si no hubo turno.
  - No lo pares con `kill -9` (deja en marcha lo que lanzó), no uses `gradlew --stop` (para también las compilaciones de otras apps) ni cierres nada que no hayas abierto tú.
  - Es idéntico en todas las apps de esta máquina: no lo cambies solo aquí.
- Responde a Alberto en español.
