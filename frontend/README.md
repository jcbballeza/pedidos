# Consola de operación de pedidos

React 19 + TypeScript estricto + TanStack Query. Lista con filtros y paginación por cursor, detalle del
pedido y cambio de estado que solo ofrece las transiciones válidas.

## Correr en local contra el servicio desplegado

```bash
npm ci
VITE_API_URL=https://orders-xxxx.a.run.app npm run dev
```

Con Apigee: `VITE_API_URL=https://api.<dominio> VITE_API_KEY=<llave> npm run dev`.

| Script | Qué hace |
| --- | --- |
| `npm run tipos` | Regenera `src/api/esquema.d.ts` desde `../contracts/openapi.yaml` |
| `npm run typecheck` / `npm run lint` | `tsc` estricto y ESLint (`no-explicit-any` como error) |
| `npm test` | Pruebas de componentes y hooks con Vitest, Testing Library y MSW |
| `npm run build` | Tipos + build de producción |

## Estructura y convenciones para los equipos

```
src/
  api/        esquema.d.ts generado del OpenAPI, tipos.ts (alias legibles), cliente.ts (fetch + ErrorDeApi),
              consultas.ts (QueryClient y política de reintentos), contexto.tsx (inyección del cliente)
  pedidos/    una carpeta por capacidad: consultas.ts (hooks de TanStack Query), componentes, reglas
              (transiciones.ts), mensajes de error, y sus pruebas al lado (*.test.tsx)
  pruebas/    servidor MSW, datos de ejemplo y render con proveedores
```

- **El contrato manda.** Los tipos salen de `contracts/openapi.yaml` con `npm run tipos`; nadie escribe a
  mano la forma de un `Pedido`. Si el contrato cambia y el código no, falla `tsc`. No se permite `any`.
- **El estado del servidor vive en TanStack Query, no en `useState`.** Cada capacidad expone hooks
  (`usePedidos`, `usePedido`, `useCambiarEstado`, `useCrearPedido`) con claves centralizadas en `claves`.
  Las mutaciones invalidan esas claves; los componentes no llaman a `fetch`.
- **Errores tipados.** `ErrorDeApi` trae `status` y `codigo` del problem+json; `mensajes.ts` los traduce para
  el operador. Solo se reintentan errores de red y 5xx; un 4xx nunca se reintenta solo.
- **409 de versión.** El `PATCH` manda `If-Match` con la versión que se está viendo. Si responde 409 se
  explica el conflicto y se recarga el pedido; el operador decide de nuevo con el estado real.
- **Doble envío.** Los botones se deshabilitan mientras la mutación está pendiente y el handler la ignora si
  ya hay una en curso. La creación conserva su `Idempotency-Key` entre reintentos del mismo formulario y
  solo genera otra después de un éxito, así un reintento nunca duplica el pedido.
- **Reglas de negocio en funciones puras** (`transiciones.ts`), probadas sin React.
- **Pruebas desde el punto de vista del usuario.** Se busca por rol y texto visible, y la red se simula con
  MSW en vez de hacer mock de los hooks, para probar el componente con su consulta real.
