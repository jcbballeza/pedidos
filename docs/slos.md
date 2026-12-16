# SLOs del servicio de pedidos

Los SLOs se definen desde lo que ve la tienda: la caja necesita crear y mover pedidos en el momento, y la
pantalla de operación necesita buscar sin esperar. Se miden sobre ventanas de 28 días.

| SLI | SLO | Justificación |
| --- | --- | --- |
| Disponibilidad de la API (`2xx`, `4xx` esperados ÷ total, sin contar `5xx`) | 99.9 % | ~40 min de presupuesto al mes. Una tienda puede operar en contingencia unos minutos, no horas. |
| Latencia de búsqueda `GET /pedidos` | p95 < 300 ms, p99 < 800 ms | Es la acción más frecuente de la pantalla; por arriba de 300 ms se percibe lenta. Con índices compuestos la consulta examina solo la página pedida. |
| Latencia de cambio de estado `PATCH /pedidos/{id}/estado` | p95 < 500 ms, p99 < 1 s | Escribe en una transacción (pedido + outbox), lo que cuesta más que una lectura. Un operador tolera medio segundo al confirmar. |
| Latencia de creación `POST /pedidos` | p95 < 500 ms | Misma transacción más la llave de idempotencia. |
| Frescura de eventos (`outbox_lag_ms`) | p95 < 5 s | El POS y las notificaciones deben reflejar el cambio casi de inmediato; el relay por Change Streams suele tardar menos de un segundo. |
| Mensajes en DLQ | 0 sostenido | Cada mensaje en DLQ es un pedido que el POS no ve. |

## Throughput

| Escenario | Objetivo |
| --- | --- |
| Operación normal | 20 solicitudes/s sostenidas por región |
| Temporada alta | 200 solicitudes/s sostenidas con picos de 400/s durante 5 minutos |

Cálculo: ~300 tiendas × 1 pedido por minuto por caja × 4 cajas en hora pico ≈ 20 escrituras/s, más
~5 lecturas por escritura desde la pantalla de operación. Temporada alta se estima en 10× el normal.
Con `max_instance_request_concurrency = 80` y 10 instancias, `orders` admite 800 solicitudes concurrentes,
suficiente para 400/s con latencias de 500 ms. La prueba de carga de esta entrega usa 10 + 2 solicitudes/s
para no salir de la capa gratuita, así que valida latencias y comportamiento, no el máximo.

## Presupuesto de error

Si en una semana se consume más del 50 % del presupuesto mensual se congela todo lo que no sea corrección
de confiabilidad hasta recuperarlo. Las alertas de `infra/monitoring.tf` disparan antes de agotarlo.
