# Estrategia de pruebas del área

**Objetivo:** que una prueba en verde signifique que el comportamiento es correcto, no solo que el código
se ejecutó.

| Nivel | Qué se prueba | Herramientas | Dónde corre |
| --- | --- | --- | --- |
| Dominio | Reglas del agregado `Pedido`: máquina de estados, versión, totales, límites de los objetos de valor | JUnit 5, AssertJ | `mvn verify`, cada push |
| Aplicación | Casos de uso con repositorio en memoria: idempotencia, conflicto de versión, paginación | JUnit 5 | `mvn verify` |
| Arquitectura | Dominio y aplicación sin Spring/Mongo/Google; adaptadores que no se usan entre sí | ArchUnit | `mvn verify` |
| Contrato | Los eventos producidos tienen la misma forma que `contracts/ejemplos`; el consumidor acepta esos ejemplos y rechaza los que rompen el contrato | JUnit + ejemplos compartidos | `mvn verify` |
| Integración | Adaptadores reales: transacción pedido + outbox en MongoDB réplica, relay a Pub/Sub, API HTTP completa, consumidor por push | Testcontainers (MongoDB 7, emulador de Pub/Sub) | `mvn verify` |
| Frontend | Hooks y componentes contra un servidor HTTP simulado: paginación, filtros, transiciones válidas, 409, doble envío | Vitest, Testing Library, MSW | `npm test` |
| Despliegue | Humo contra la URL real: idempotencia, 409, 422, eventos en Pub/Sub, DLQ, Apigee y Cloud Armor | JUnit (`DespliegueE2E`, perfil `e2e`) | Manual tras liberar |
| Carga | Latencias contra los SLOs | k6 | Antes de temporada alta |

## Quality gates (el pipeline no despliega si falla alguno)

- Todas las pruebas de los niveles anteriores, excepto despliegue y carga.
- **Cobertura JaCoCo**: dominio ≥ 90 % de líneas y ≥ 85 % de ramas; aplicación ≥ 80 % y ≥ 70 %.
- **Mutantes PIT en el dominio ≥ 90 %** (hoy 100 %: 51 de 51).
- Frontend: `tsc` estricto, ESLint con `no-explicit-any` y Vitest.

## Cómo se evita que una prueba pase aunque el código esté mal

- **Pruebas de mutación.** La cobertura solo dice que una línea se ejecutó. PIT cambia el código (invierte
  condiciones, mueve límites, cambia valores de retorno) y exige que alguna prueba falle. Cuando se activó,
  4 mutantes sobrevivían: por ejemplo, cambiar `valor < 1` por `valor <= 1` en `Cantidad` no rompía nada.
  `LimitesDelDominioTest` prueba los extremos exactos y ahora los mata todos.
- **Aserciones sobre efectos, no sobre llamadas.** Las pruebas revisan el estado final (documentos en el
  outbox, mensajes recibidos en Pub/Sub, encabezados HTTP) en vez de verificar que se llamó a un mock.
- **Probar lo que no debe pasar.** Un 409 o un 422 no deja eventos extra en el outbox; un doble clic manda
  una sola petición; un mensaje fuera de contrato no llega al POS.
- **Infraestructura real en integración.** MongoDB con réplica (las transacciones y los Change Streams no
  existen en un mock) y el emulador de Pub/Sub con orden por llave.
- **Datos que fallarían ante un error.** Valores distintos por campo, fechas iguales para forzar el desempate
  de la paginación, y verificar el pedido exacto (`containsExactly`) en vez de solo contar.
- **Ver la prueba fallar primero.** Cada prueba nueva se escribe o se valida rompiendo a propósito el código
  que protege.
