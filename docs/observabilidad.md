# Observabilidad

## Logs estructurados (Cloud Logging)

`FormatoCloudLogging` escribe una línea JSON por evento con `severity`, `message`, los pares clave-valor del
log (`pedidoId`, `eventoId`, `tipo`, `lagMs`, `intento`…) y, cuando hay traza activa,
`logging.googleapis.com/trace` y `logging.googleapis.com/spanId`. Con esos dos campos Cloud Logging agrupa
los logs bajo su traza y el explorador de trazas muestra los logs de cada span.

Consultas útiles:

```
resource.labels.service_name="publisher" jsonPayload.message="evento publicado"
resource.labels.service_name="pos-adapter" jsonPayload.message="mensaje inválido, irá a la cola de errores"
jsonPayload.pedidoId="<id>"
```

## Métricas

| Métrica | Origen |
| --- | --- |
| `run.googleapis.com/request_latencies`, `request_count` por `response_code_class` | Cloud Run |
| `logging/user/outbox_lag_ms` (distribución) | Log del relay, `infra/monitoring.tf` |
| `pubsub.googleapis.com/subscription/num_undelivered_messages`, `oldest_unacked_message_age` | Pub/Sub |

## Trazas que cruzan la publicación del evento (OpenTelemetry → Cloud Trace)

`servicio` y `consumidor-pos` usan Micrometer Tracing con el puente de OpenTelemetry y exportan a Cloud
Trace por OTLP/HTTP (`https://telemetry.googleapis.com/v1/traces`) cuando corren en Cloud Run. El
exportador es el estándar de OpenTelemetry (`opentelemetry-exporter-otlp`); `CloudTraceConfig` le agrega
en cada envío el token de las credenciales del servicio y el proyecto (`GOOGLE_CLOUD_PROJECT`), que también
va como atributo `gcp.project_id` del recurso. El contexto viaja así:

1. `POST /pedidos` o `PATCH /pedidos/{id}/estado` abre el span HTTP en `orders`.
2. Dentro de la transacción, cada documento del outbox guarda `traza.traceparent` (W3C Trace Context).
3. El relay (`publisher`) abre `orders.events publicar` como hijo de ese `traceparent` y lo agrega como
   atributo `traceparent` del mensaje de Pub/Sub.
4. `pos-adapter` lee el atributo del push y abre `orders.events procesar` como hijo.

Resultado: en Cloud Trace una sola traza muestra la petición HTTP, la publicación (aunque ocurra después y
en otro servicio) y el consumo en el POS. `FlujoHttpPubSubIT` verifica que el `traceparent` del outbox y el
del mensaje publicado comparten el mismo trace id.

Muestreo: `TRACE_SAMPLING` (1.0 por defecto para la evaluación; 0.1 en temporada alta).
Permisos: `roles/telemetry.tracesWriter` para `orders`, `publisher` y `pos-adapter`, y las APIs
`telemetry.googleapis.com` y `cloudtrace.googleapis.com` habilitadas (`infra/trazas.tf`).

Cloud Run y Apigee mandan el `traceparent` marcado como no muestreado. `MuestreoConfig` decide por su
cuenta con `TRACE_SAMPLING` en ese caso, para que esas solicitudes sí aparezcan en Cloud Trace; si el origen
ya muestreó, la traza continúa. Los comandos de MongoDB solo se trazan dentro de una traza activa
(`TrazasMongoConfig`), así el change stream del relay no genera trazas sueltas.

## Alertas (`infra/monitoring.tf`)

| Alerta | Condición |
| --- | --- |
| Hay mensajes en la cola de errores | Alguna `dlq-*-revision` con más de 0 mensajes durante 1 min |
| orders: p95 de latencia arriba del SLO | p95 > 500 ms durante 10 min |
| orders: respuestas 5xx | Más de 5 respuestas 5xx en 5 min |

Todas notifican al canal de correo `alert_email` y enlazan su runbook.

## Runbook: mensajes en la DLQ

1. **Identificar el consumidor**: la suscripción que alertó (`dlq-pos-revision`, `dlq-notif-revision`,
   `dlq-bq-revision`).
2. **Ver los mensajes sin consumirlos**:
   `gcloud pubsub subscriptions pull dlq-pos-revision --limit 5 --format=json`
   (sin `--auto-ack` siguen en la cola). El atributo `CloudPubSubDeadLetterSourceDeliveryCount` dice
   cuántas veces se intentó.
3. **Encontrar la causa** en los logs del consumidor con el `eventoId` o el `pedidoId` del mensaje:
   - `mensaje inválido, irá a la cola de errores`: el productor rompió el contrato. Revisar el último
     despliegue de `orders`/`publisher` y regresar la revisión si coincide.
   - `POS no disponible`: el POS estuvo caído más que los 5 intentos. Confirmar que ya responde.
4. **Corregir y reprocesar**: una vez resuelta la causa, volver a publicar los mensajes en `orders.events`
   con sus mismos atributos (el consumidor deduplica por `eventoId`, reprocesar es seguro) y hacer ack en
   la DLQ.
5. **Cerrar**: la alerta se resuelve sola cuando la suscripción queda en 0.

## Runbook: latencia alta en orders

1. ¿Coincide con una liberación? Revisar `gcloud run revisions list --service orders`. Si sí, regresar el
   tráfico a la revisión anterior (`docs/liberacion.md`).
2. Abrir Cloud Trace filtrando por `orders` y latencia > 500 ms: ver si el tiempo está en MongoDB (spans de
   la petición sin hijos rápidos) o en la propia instancia.
3. Revisar instancias y CPU de `orders` en Cloud Run: si está en `max_instance_count`, subirlo.
4. Revisar Atlas (métricas del clúster, consultas lentas en el Profiler). Una consulta con `COLLSCAN`
   indica un índice faltante (ver `docs/pruebas-de-carga.md`).

## Runbook: errores 5xx en orders

1. Si hay una liberación en curso, el pipeline ya debió regresar el tráfico; si no, hacerlo a mano.
2. Buscar en Cloud Logging `resource.labels.service_name="orders" severity>=ERROR` y abrir la traza del
   primer error.
3. Si el error es de conexión a MongoDB, revisar el secreto `mongo-uri`, el acceso de red de Atlas y el
   estado del clúster.
