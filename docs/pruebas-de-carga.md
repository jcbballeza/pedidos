# Prueba de carga

## Qué se prueba

`loadtest/pedidos.js` (k6) corre dos escenarios en paralelo durante 2 minutos:

| Escenario | Tasa | Operaciones |
| --- | --- | --- |
| `busqueda` | 10 solicitudes/s | `GET /pedidos?tiendaId=…[&estado=…]&limite=20` |
| `cambio_de_estado` | 2 iteraciones/s | `POST /pedidos` y luego `PATCH` CREADO→CONFIRMADO→EN_PREPARACION con `If-Match` |

Son unas 2 900 solicitudes en total: cabe en la capa gratuita de Cloud Run, Pub/Sub y Atlas M0. Los
umbrales del script son los SLOs de `docs/slos.md`; si alguno no se cumple, k6 termina con error.

## Cómo correrla contra Cloud Run

```bash
cd ~/pedidos/pedidos
docker run --rm -v $PWD/loadtest:/scripts:ro \
  -e API_URL=$ORDERS_URL \
  -e TOKEN=$(gcloud auth print-identity-token) \
  grafana/k6 run --summary-export=/scripts/resultado.json /scripts/pedidos.js
```

`TOKEN` solo hace falta si `orders` no es público. Con Apigee: `-e API_URL=https://api.<dominio> -e API_KEY=…`.
Variables opcionales: `DURACION`, `RPS_BUSQUEDA`, `RPS_CAMBIO`.

## Resultados en Cloud Run

### Corrida 1: configuración inicial

`orders-00014-wup`, us-central1, a través de Apigee, 2 minutos, 1 963 solicitudes.

| Operación | p50 | p95 | p99 | Errores | SLO |
| --- | --- | --- | --- | --- | --- |
| Búsqueda | 373 ms | 847 ms | 1 010 ms | 0 % | p95 < 300 ms ❌ |
| Cambio de estado | 79 ms | 913 ms | 985 ms | 0 % | p95 < 500 ms ❌ |
| Creación | 331 ms | 904 ms | 948 ms | 0 % | p95 < 500 ms ❌ |

No hubo errores, pero ningún umbral de latencia se cumplió.

### Diagnóstico

Cada hipótesis se probó con una medición y se descartó o confirmó con datos:

| Hipótesis | Prueba | Resultado |
| --- | --- | --- |
| Apigee, Cloud Armor o el balanceador | Misma carga directo a la URL de Cloud Run | Mismas latencias. Descartada |
| Consulta sin índice | `explain` en Atlas de la consulta de k6 | IXSCAN, 20 documentos, 0 ms. Descartada |
| CPU estrangulado o una sola instancia | `cpu_idle = false` y concurrencia 20 (corrida 2); métricas de Cloud Run | CPU p99 23 %, 3 instancias activas, búsqueda igual. Descartada |
| Red entre el cliente y Cloud Run | Access log de Tomcat contra `httpRequest.latency` de Cloud Run | La app mide lo mismo que Cloud Run (GET p50 147 contra 154 ms). El tiempo está dentro de la app |
| Pool de conexiones a Atlas | Logs `DEBUG` de `org.mongodb.driver.connection` | Cero conexiones nuevas durante la prueba. Descartada |
| Hilos virtuales anclados con 1 vCPU | `SPRING_THREADS_VIRTUAL_ENABLED=false` | Sin mejora. Descartada |
| Límite de operaciones del clúster compartido M0 | Duración de cada comando (`org.mongodb.driver.protocol.command` en `DEBUG`) a ritmo completo y a mitad de ritmo | Confirmada |

Duración de los comandos a MongoDB medida por el driver, en todas las solicitudes:

| Comando | 12 solicitudes/s: p50 | p95 | 6 solicitudes/s: p50 | p95 |
| --- | --- | --- | --- | --- |
| find | 174 ms | 792 ms | 3 ms | 4 ms |
| update | 3 ms | 791 ms | 3 ms | 4 ms |
| insert | 3 ms | 10 ms | 2 ms | 3 ms |
| commitTransaction | 6 ms | 17 ms | 6 ms | 7 ms |

A ritmo completo los comandos son bimodales: o tardan 3 ms o esperan hasta ~840 ms, incluso un `update`
por `_id` que no depende de ningún plan de consulta. A la mitad de ritmo la misma consulta tarda 3–4 ms.
El servicio no es el cuello de botella: lo es el clúster Atlas M0, compartido y gratuito, que retiene las
operaciones cuando se rebasa su capacidad. Las trazas no lo mostraban porque Apigee propaga el contexto de
traza sin muestrear y la mayoría de las búsquedas no se exportaron; la medición por comando sí cubre todas.

Medición por comando, reproducible:

```bash
gcloud run services update orders --region us-central1 --update-env-vars LOGGING_LEVEL_ORG_MONGODB_DRIVER_PROTOCOL_COMMAND=DEBUG
gcloud logging read 'resource.labels.service_name="orders" jsonPayload.message:"succeeded"' --format='value(jsonPayload.message)' \
  | sed -nE 's/^Command "([a-zA-Z]+)".* in ([0-9.]+) ms.*/\1 \2/p'
```

### Corrida 3: mitad de ritmo

5 búsquedas/s y 1 cambio de estado/s, 1 minuto, por Apigee, cliente en us-east1.

| Operación | p50 | p95 | p99 | Errores | SLO |
| --- | --- | --- | --- | --- | --- |
| Búsqueda | 74 ms | 285 ms | 356 ms | 0 % | p95 < 300 ms ✅ |
| Cambio de estado | 76 ms | 96 ms | 139 ms | 0 % | p95 < 500 ms ✅ |
| Creación | 81 ms | 334 ms | 574 ms | 0 % | p95 < 500 ms ✅ |

Con el clúster dentro de su capacidad los tres SLOs se cumplen, aun midiendo desde Cloud Shell en us-east1
(unos 50 ms de red más que desde us-central1).

### Conclusión y acción

- **Cuello de botella:** capacidad de Atlas M0. El servicio cumple los SLOs hasta ~6 solicitudes/s con esta
  mezcla y se degrada a 12 solicitudes/s.
- **Para producción:** clúster dedicado (M10 o superior) en la misma región que Cloud Run, conectado por
  Private Service Connect. Es la única acción que mueve la latencia de forma importante; repetir la corrida
  de 12 solicitudes/s después del cambio.
- **Lo que se mantiene:** `cpu_idle = false` y concurrencia 20 en `orders` no resolvieron este problema, pero
  quitan las pausas de la JVM entre solicitudes y bajaron el p95 de creación de 904 a 693 ms.
- **Observabilidad:** la alerta `latencia_orders` (p95 > 500 ms) se habría disparado en esta prueba, que es
  lo esperado. Para ver estas esperas en las trazas, `orders` debe muestrear por su cuenta las solicitudes
  que llegan de Apigee sin muestreo.

## Cuello de botella previo: búsquedas sin índice que las cubra

**Síntoma.** La pantalla de operación abre sin filtros y permite filtrar solo por estado. Esas consultas
(`{}` y `{estado}` ordenadas por `creadoEn`) no tenían un índice que empezara por esos campos: los índices
existentes empezaban por `tiendaId`. MongoDB hacía un recorrido completo de la colección (`COLLSCAN`) y
ordenaba en memoria para devolver solo 20 pedidos. Su costo crece con el número de pedidos, no con el
tamaño de la página, así que en temporada alta habría sido la primera consulta en degradarse.

**Medición.** `loadtest/indices-mongo.js` carga 200 000 pedidos en un MongoDB 7 local y compara el plan
(`explain("executionStats")`) con los índices anteriores y con los nuevos:

| Consulta (página de 21) | Antes: docs examinados | Antes: tiempo | Después: docs examinados | Después: tiempo |
| --- | --- | --- | --- | --- |
| Sin filtros | 200 000 (COLLSCAN + sort en memoria) | 108 ms | 21 (IXSCAN) | 2 ms |
| `estado=CONFIRMADO` | 200 000 (COLLSCAN + sort en memoria) | 90 ms | 21 (IXSCAN) | 2 ms |
| `tiendaId=t-7` | 21 | 2 ms | 21 | 4 ms |
| `tiendaId` + `estado` | 21 | 0 ms | 21 | 0 ms |

Reproducir: `docker run -d --name m mongo:7.0 && docker cp loadtest/indices-mongo.js m:/tmp/ && docker exec m mongosh --quiet /tmp/indices-mongo.js`.

**Corrección.** `IndicesMongo` crea `creado_id` y `estado_creado_id`, y agrega `_id` como desempate a los
índices por tienda (`tienda_creado_id`, `tienda_estado_creado_id`). El `_id` en el índice es lo que permite
la paginación por cursor (`creadoEn`, `_id`) sin repetir ni perder pedidos cuando varios comparten fecha.
La paginación por cursor también evita el otro problema clásico: con `skip`, la página 50 obliga a recorrer
las 49 anteriores.

**Siguiente cuello de botella esperado.** En escritura, cada creación hace una transacción con tres
inserciones (llave, pedido, outbox). Con un M0 compartido la latencia de commit domina el p95 de creación y
de cambio de estado. Para temporada alta: Atlas M10+ conectado por Private Service Connect (menos saltos de
red que por internet) y `min_instance_count` mayor en `orders` para que los arranques en frío no aparezcan
en el p99.

## Validación local del script

Antes de correrlo en GCP el script se ejecutó 30 segundos contra el servicio local (MongoDB 7 en Docker)
para confirmar que los escenarios y los umbrales funcionan: 521 solicitudes, 0 % de errores, búsqueda
p95 8.9 ms, cambio de estado p95 13.4 ms. Estos números no sustituyen a la corrida en Cloud Run: no hay
red ni Atlas de por medio.
