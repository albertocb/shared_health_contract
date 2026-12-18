# Shared Health Contract

Librería para que **EarnBurn** (entreno) y **Pollo y Arroz** (nutrición) compartan datos en el mismo móvil Android, sin servidor y sin internet.

- **El contrato** ([`contract/contract.json`](contract/contract.json)): qué datos se comparten, con qué nombres y tipos, y qué app es dueña de cada uno.
- **Un módulo Expo** con un `ContentProvider` de solo lectura en Kotlin: cada app publica sus datos y la otra los lee.
- **Un config plugin** que añade el provider y la visibilidad de paquetes al `AndroidManifest` de cada app.
- **Health Connect** para los datos estándar (peso, % de grasa, sesiones…), documentado en el contrato.

```ts
import { publish, read, addDays, localDate } from 'shared-health-contract';

// En EarnBurn
await publish('training_days', rows);

// En Pollo y Arroz
const today = await read('earnburn', 'training_days', { from: localDate(), to: localDate() });
if (today.status === 'ok' && today.rows[0]?.is_training_day) {
  // más carbohidratos hoy
}
```

## Documentación

- [docs/plan.md](docs/plan.md): contexto, decisiones, estado, cómo integrarla en cada app. **Empieza por aquí.**
- [docs/contract.md](docs/contract.md): cada dataset y columna, y cómo cambiar el contrato.
- [docs/content-provider.md](docs/content-provider.md): cómo funciona por dentro y por qué es seguro.

## Desarrollo

```bash
npm run generate   # tras editar contract/contract.json
npm test
```

## Licencia

MIT
