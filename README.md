# Plataforma de pedidos

Arquitectura de referencia: servicio de pedidos en Java 21 + Spring Boot sobre Cloud Run, con
arquitectura hexagonal y DDD, outbox transaccional en MongoDB Atlas, eventos en Pub/Sub ordenados por
pedido y un consumidor POS idempotente con reintentos y cola de errores.

![Diagrama](docs/diagrama.png)

| Carpeta | Qué es |
| --- | --- |
| `contracts` | **Contract-first:** `openapi.yaml` (API REST), `asyncapi.yaml` (eventos) y `ejemplos/` que verifican las pruebas de productor y consumidor |
| `services/pedidos` | Maven multi-módulo (Java 21, Spring Boot 3.5) |
| `  dominio` | Java puro: agregado `Pedido`, value objects, máquina de estados, eventos `PedidoCreado` / `EstadoCambiado` |
| `  aplicacion` | Casos de uso y puertos (entrada y salida); sin frameworks |
| `  servicio` | Adaptadores: REST, MongoDB (transacción pedido + outbox + idempotencia) y relay del outbox a Pub/Sub. Una imagen, dos despliegues: `orders` (API) y `publisher` (perfil `relay`) |
| `  consumidor-pos` | Otro contexto acotado: consume `EstadoCambiado` por push, deduplica por `eventoId`, guarda de versión, POS simulado. Despliega como `pos-adapter` |
| `services/notifications` | Notificaciones simuladas (Node), consumidor del mismo contrato |
| `frontend` | Consola de operación (React + TypeScript + TanStack Query); con balanceador, entra por IAP. Convenciones en `frontend/README.md` |
| `infra` | Terraform: Cloud Run, Pub/Sub con DLQ por suscripción, BigQuery, VPC, balanceador + Cloud Armor + IAP, Apigee, IAM, Workload Identity, monitoreo |
| `apigee` | Proxy `pedidos-v1`: API key, cuota, spike arrest, VerifyJWT opcional y token de identidad hacia Cloud Run |
| `scripts` | `deploy-apigee.sh` (proxy y API keys) y `liberar-canario.sh` (canario con rollback automático) |
| `loadtest` | Prueba de carga con k6 (búsqueda y cambio de estado) y `indices-mongo.js` (diagnóstico de índices) |
| `docs` | `modelado-mongodb.md`, `seguridad.md`, `liberacion.md`, `slos.md`, `observabilidad.md` (trazas, alertas y runbooks), `pruebas-de-carga.md`, `estrategia-pruebas.md` y `ejecucion-local.pdf` |

## Cómo se cubre cada requisito

| Requisito | Dónde |
| --- | --- |
| OpenAPI y AsyncAPI | `contracts/` |
| Hexagonal + DDD, sin MVC en el dominio | Módulos `dominio` y `aplicacion` sin Spring ni Mongo (lo impone `maven-enforcer` y lo verifica ArchUnit en `ArquitecturaTest`) |
| Versión optimista (409) | `ETag` / `If-Match` → `replaceOne` con filtro de versión; 428 sin `If-Match` |
| Idempotency-Key | Huella SHA-256 del comando; repetido devuelve lo mismo, otro cuerpo → 422; TTL 24 h |
| Outbox | Pedido + evento + llave en una transacción; relay por Change Streams con resume token y barrido de respaldo; ordering key = `pedidoId` |
| Consumidor idempotente, reintentos y DLQ | `consumidor-pos`: dedupe por `eventoId`, guarda de versión con `$max`, 503 → backoff de Pub/Sub, 5 intentos → `orders.events.dlq-pos` |
| Modelo Mongo y shard key | `docs/modelado-mongodb.md` |
| Seguridad | `docs/seguridad.md`; resource server OAuth2 con scopes (`OIDC_ENABLED`), Secret Manager, validación en DTO y dominio |
| Pruebas | Unitarias (dominio, casos de uso), arquitectura (ArchUnit), contrato (ejemplos compartidos) e integración con Testcontainers (MongoDB réplica y emulador de Pub/Sub); humo contra el despliegue con `-Pe2e` |
| Frontend | `frontend/`: filtros, paginación por cursor, detalle, solo transiciones válidas, 409 y doble envío; tipos generados del OpenAPI y pruebas con Vitest + MSW |
| Terraform y CI/CD | `infra/` y `.github/workflows/ci-cd.yml`: quality gates (JaCoCo y PIT en dominio), imagen en Artifact Registry, canario en Cloud Run; WIF sin llaves |
| Estrategia de liberación | `docs/liberacion.md` |
| SLOs y carga | `docs/slos.md`, `docs/pruebas-de-carga.md` |
| Observabilidad | `docs/observabilidad.md`: logs estructurados, métricas, trazas OpenTelemetry → Cloud Trace a través del outbox y Pub/Sub, alertas con runbook |
| Estrategia de pruebas | `docs/estrategia-pruebas.md` |

## Correr local

Guía completa en `docs/ejecucion-local.pdf`. Lo mínimo:

```bash
docker compose up --build -d        # MongoDB, emulador de Pub/Sub, servicios y frontend
cd services/pedidos && mvn verify   # unitarias + integración + cobertura + mutantes (requiere Docker)
mvn -Pe2e verify -pl servicio -am   # humo contra el despliegue (ORDERS_URL, ver DespliegueE2E)
```

## API (`contracts/openapi.yaml`)

| Método | Ruta | Notas |
| --- | --- | --- |
| POST | `/pedidos` | Requiere `Idempotency-Key`; 201 con `Location` y `ETag` |
| GET | `/pedidos?tiendaId=&estado=&limite=&cursor=` | Más recientes primero, máximo 100; `siguiente` trae el cursor de la página siguiente |
| GET | `/pedidos/{id}` | Versión en `ETag` |
| PATCH | `/pedidos/{id}/estado` | Requiere `If-Match`; 409 si cambió, 422 si la transición no es válida, 428 sin `If-Match` |
| GET | `/health` | `{"status":"UP"}` |

Errores en `application/problem+json` (RFC 9457) con `codigo` estable.

## Eventos (`contracts/asyncapi.yaml`)

```json
{
  "eventoId": "uuid",
  "tipo": "EstadoCambiado",
  "versionEsquema": 1,
  "pedidoId": "uuid",
  "version": 2,
  "ocurridoEn": "2026-12-09T18:30:00Z",
  "datos": { "tiendaId": "tienda-001", "estadoAnterior": "CREADO", "estadoNuevo": "CONFIRMADO" }
}
```

Atributos de Pub/Sub: `eventoId`, `tipo`, `pedidoId`, `version` y `traceparent` (W3C). Al menos una vez y en orden por pedido.
Cambios compatibles solo agregan campos; uno incompatible sube `versionEsquema`.

## Fases

- **Fase 1** (valores por defecto de Terraform): Cloud Run público, Atlas por internet, Pub/Sub, BigQuery.
- **Fase 2**: `domain`, `iap_members` y `enable_apigee = true` en `terraform.tfvars` agregan el balanceador, Cloud Armor, IAP y Apigee. Atlas por Private Service Connect se conecta a `pedidos-vpc` desde el asistente de Atlas (requiere M10+).
