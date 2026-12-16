# Estrategia de liberación

El servicio opera tiendas físicas: una liberación mala en temporada alta detiene cajas. Por eso ninguna
versión recibe todo el tráfico de golpe y regresar a la anterior toma segundos, sin reconstruir nada.

## Flujo en el pipeline (`.github/workflows/ci-cd.yml`)

1. **Pruebas y quality gates** (`mvn verify`): unitarias, arquitectura, contrato, integración con
   Testcontainers, cobertura JaCoCo y mutantes PIT sobre el dominio. Si algo falla, no se construye imagen.
2. **Imagen inmutable** etiquetada con el SHA del commit en Artifact Registry.
3. **Revisión candidata sin tráfico**: `gcloud run deploy --no-traffic --tag canario`. Cloud Run solo la
   marca lista si pasa el `startup_probe` (`/health`).
4. **Canario progresivo** (`scripts/liberar-canario.sh`): 10 % → 50 % → 100 %, con una ventana de
   observación de 3 minutos en cada paso. Los pasos, la ventana y el umbral se ajustan con las variables
   del repo `CANARIO_PASOS`, `CANARIO_ESPERA_SEGUNDOS` y `CANARIO_MAX_5XX`.
5. **Rollback automático**: si la revisión candidata registra más respuestas 5xx que el umbral durante la
   ventana, el script regresa el 100 % del tráfico a la revisión estable y el job falla.

`publisher` (relay del outbox) no recibe tráfico HTTP; se actualiza directo porque dos revisiones
publicando en paralelo duplicarían trabajo. Es seguro porque el consumidor deduplica por `eventoId`.

## Autenticación del pipeline sin llaves

GitHub Actions usa **Workload Identity Federation** (`infra/github.tf`): el token OIDC del job se cambia por
credenciales de corta duración de `github-deployer`, y solo para el repositorio configurado en
`attribute.repository`. Se eligió sobre un secreto con la llave JSON porque no hay nada que rotar ni que
pueda filtrarse desde el repositorio, y las credenciales expiran al terminar el job. La cuenta solo tiene
`run.developer`, `artifactregistry.writer` y `logging.viewer` (para leer los 5xx del canario).

## Criterios para detener una liberación

Se detiene (y se regresa) si durante cualquier paso del canario ocurre algo de esto:

| Señal | Umbral | Dónde se ve |
| --- | --- | --- |
| Respuestas 5xx de la revisión candidata | > `CANARIO_MAX_5XX` (0 por defecto) en la ventana | Automático en el pipeline |
| p95 de `orders` | > 500 ms por 10 min | Alerta `orders: p95 de latencia arriba del SLO` |
| Mensajes en cualquier `dlq-*-revision` | > 0 | Alerta `Hay mensajes en la cola de errores` |
| `outbox_lag_ms` p95 | > 5 s | Métrica en Cloud Monitoring |

Las dos últimas no las revisa el script; las vigila quien libera durante la ventana.

## Rollback manual

```bash
gcloud run revisions list --service orders --region $REGION
gcloud run services update-traffic orders --region $REGION --to-revisions <REVISION_ESTABLE>=100
```

El cambio de tráfico es inmediato y no reinicia instancias. Como los contratos solo agregan campos
(`versionEsquema` sube únicamente con cambios incompatibles), una revisión anterior sigue entendiendo los
eventos y los documentos que escribió la nueva.

## Temporada alta

- **Congelamiento**: solo correcciones; cada una con el canario completo y ventanas de 10 minutos
  (`CANARIO_ESPERA_SEGUNDOS=600`).
- **Capacidad**: `min_instance_count` de `orders` sube antes del pico para evitar arranques en frío, y el
  límite de concurrencia se valida con la prueba de carga (`docs/pruebas-de-carga.md`).
- **Cambios de esquema en MongoDB** siempre en dos pasos: primero código que tolera ambos formatos, después
  la migración. Así el rollback nunca depende de deshacer datos.
- **Al terminar la evaluación**: `terraform destroy` en `infra/`.
