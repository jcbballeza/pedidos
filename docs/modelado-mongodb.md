# Modelado en MongoDB: servicio de pedidos

Este documento explica cómo se guardan los pedidos y por qué. El código está en
`services/pedidos/servicio/.../adaptador/salida/mongo`. Los índices se crean al arrancar en `IndicesMongo`.

## 1. Colecciones

| Colección | Qué guarda | `_id` | Vida |
|---|---|---|---|
| `pedidos` | El agregado Pedido completo | `pedidoId` (UUID v4, texto) | Permanente; candidatos a Atlas Online Archive los ENTREGADO/CANCELADO de más de 90 días |
| `pedidos_outbox` | Eventos por publicar (outbox) | `eventoId` | TTL 7 días después de `publicadoEn` |
| `pedidos_idempotencia` | `Idempotency-Key` → huella del cuerpo + `pedidoId` | la llave | TTL 24 h por `creadoEn` |
| `pedidos_relay` | Resume token del Change Stream | `"outbox"` | Un documento |

En la base `pos_adapter`, el consumidor POS tiene `eventos_procesados` (TTL 7 d) y `versiones_pedido` (TTL 90 d).

Documento de ejemplo en `pedidos`:

```json
{
  "_id": "0b8e7c1d-2f3a-4b5c-8d9e-0f1a2b3c4d5e",
  "clienteId": "cliente-42",
  "tiendaId": "tienda-001",
  "estado": "CONFIRMADO",
  "version": 2,
  "moneda": "MXN",
  "total": { "$numberDecimal": "90.00" },
  "lineas": [ { "sku": "CAFE-AMERICANO", "cantidad": 2, "precioUnitario": { "$numberDecimal": "45.00" } } ],
  "historial": [
    { "estado": "CREADO", "version": 1, "en": { "$date": "2026-12-09T18:29:00Z" } },
    { "estado": "CONFIRMADO", "version": 2, "en": { "$date": "2026-12-09T18:30:00Z" } }
  ],
  "creadoEn": { "$date": "2026-12-09T18:29:00Z" },
  "actualizadoEn": { "$date": "2026-12-09T18:30:00Z" }
}
```

## 2. Embebido o referencia

Regla: se embebe lo que **se lee junto, cambia junto y tiene tamaño acotado**. Se referencia lo que tiene
vida propia o crece sin límite.

| Dato | Decisión | Por qué |
|---|---|---|
| Líneas | **Embebidas** | Son parte del agregado: no existen sin el pedido, se validan juntas (invariante de total) y se leen siempre juntas. Máximo 100 líneas (regla de dominio), unos 10 KB, muy lejos del límite de 16 MB. |
| Historial de estados | **Embebido** | Acotado por la máquina de estados (6 estados como máximo, cada transición es un paso hacia adelante), así que nunca pasa de unas cuantas entradas. Se muestra con el pedido. |
| Cliente | **Referencia** (`clienteId`) | Pertenece a otro contexto (CRM). Sus datos cambian (dirección, nombre) y no deben reescribir pedidos viejos. Si algún dato del cliente fuera parte del hecho de compra (p. ej. RFC para factura), se copia como *snapshot*, no como referencia viva. |
| Tienda | **Referencia** (`tiendaId`) | Catálogo de tiendas en otro servicio; aquí solo filtra y particiona. |
| Producto | **Referencia + snapshot de precio** | `sku` es la referencia; `precioUnitario` se copia porque el pedido debe conservar el precio con el que se vendió aunque el catálogo cambie. |
| Eventos (outbox) | **Colección aparte** | Ciclo de vida distinto (se borran al publicarse) y otro patrón de acceso (el relay los lee por `publicadoEn`). Embeberlos haría crecer el pedido y obligaría al relay a leer pedidos. |

Dinero: `Decimal128`, nunca `double` (69.99 × 3 debe ser 209.97 exacto). En JSON se expone como texto.

## 3. Índices

Cada índice responde a una consulta real; ninguno "por si acaso" (cada índice cuesta en cada escritura).

| Índice | Consulta que atiende | Nota |
|---|---|---|
| `_id` | `GET /pedidos/{id}`, `PATCH` (filtro `_id` + `version`) | El filtro por versión no necesita índice: `_id` ya ubica un documento. |
| `{tiendaId:1, creadoEn:-1}` | `GET /pedidos?tiendaId=…` (pantalla de la tienda, más recientes primero) | Igualdad y luego orden (regla ESR: Equality, Sort, Range): sin ordenar en memoria. |
| `{tiendaId:1, estado:1, creadoEn:-1}` | `GET /pedidos?tiendaId=…&estado=CONFIRMADO` (cola de cocina) | ESR otra vez. Hace redundante al anterior solo si siempre se filtrara por estado, cosa que no pasa. |
| `{clienteId:1, creadoEn:-1}` | Historial del cliente (app) | |
| outbox `{publicadoEn:1, creadoEn:1}` | Barrido del relay: `publicadoEn: null` ordenado por `creadoEn` | Solo los pendientes son pocos; el índice evita recorrer los publicados. |
| outbox TTL `publicadoEn` 7 d | Limpieza | El TTL ignora documentos con `publicadoEn: null`, así que un evento sin publicar nunca se borra. |
| idempotencia TTL `creadoEn` 24 h | Limpieza | 24 h cubre de sobra los reintentos de un cliente. |

Se verifican con `explain("executionStats")`: `totalDocsExamined` ≈ `nReturned` e `IXSCAN` sin `SORT`.
`auto-index-creation` de Spring está apagado: los índices se declaran explícitamente con nombre.

## 4. Concurrencia y atomicidad

- **Versión optimista:** `replaceOne({_id, version: v}, nuevo)`; si `matchedCount == 0` y el pedido existe,
  es 409 con la versión actual. Sin bloqueos, ideal para muchas lecturas y pocos conflictos.
- **Transacción multi-documento** (pedido + outbox + llave de idempotencia): o se guarda todo o nada. Es la
  base del outbox: no puede haber pedido sin evento ni evento sin pedido. Se reintenta ante
  `TransientTransactionError` (hasta 3 veces). Requiere réplica (Atlas siempre lo es).
- **Idempotencia:** la llave se inserta primero en la transacción; si otra petición con la misma llave ganó
  la carrera, el `_id` duplicado aborta la transacción y se devuelve el pedido ganador.
- **Write concern `majority`** (cadena de conexión de Atlas): un pedido confirmado sobrevive a la caída del primario.

## 5. Temporada alta: shard key

### Situación actual

Atlas **M10 es un replica set sin sharding** (el sharding empieza en M30). Con 3 nodos y los índices de
arriba, un M10/M20 aguanta cientos de escrituras por segundo. El orden para escalar es:
1) subir de tier (vertical), 2) Online Archive para sacar pedidos viejos, 3) sharding. Este diseño deja
listo el paso 3 sin cambiar código.

### Patrones de acceso en temporada alta

1. Alta de pedidos: muchas escrituras repartidas en el tiempo y en tiendas (pico de Buen Fin / diciembre).
2. Lectura y cambio de un pedido por `_id`: la operación más frecuente (POS, consumidores, apps).
3. Listado por tienda: menos frecuente (pantallas de tienda), con `limite ≤ 100`.

### Recomendación: `{ _id: "hashed" }` en `pedidos`

```javascript
sh.shardCollection("pedidos.pedidos", { _id: "hashed" })
sh.shardCollection("pedidos.pedidos_outbox", { pedidoId: "hashed" })
sh.shardCollection("pedidos.pedidos_idempotencia", { _id: "hashed" })
```

| Criterio | `{_id: hashed}` |
|---|---|
| Cardinalidad | Máxima (un valor por pedido). |
| Frecuencia | Uniforme: ningún valor se repite. |
| Monotonía | El UUID v4 ya es aleatorio y el hash lo garantiza: no hay "último chunk caliente". |
| Escrituras | Se reparten parejo entre shards desde el primer día (los chunks iniciales ya se crean repartidos). |
| Lectura/cambio por id (patrón 2) | **Dirigida a un shard**: incluye la shard key completa. |
| Listado por tienda (patrón 3) | Scatter-gather: cada shard usa su índice `{tiendaId, creadoEn}` y devuelve como máximo `limite`; mongos mezcla. Con 2 a 4 shards y `limite ≤ 100` es barato. |
| Transacción pedido + outbox | Puede cruzar shards (transacción distribuida, 2PC): algo más de latencia, mismo contrato. Con el outbox por `pedidoId: hashed` el documento del evento cae en el mismo shard que su pedido, así que la transacción suele quedarse en un shard. |

### Alternativa evaluada: `{ tiendaId: 1, _id: 1 }`

- A favor: el listado por tienda va a uno o pocos shards (zone sharding por región posible).
- En contra: `GET/PATCH /pedidos/{id}` no trae `tiendaId`, así que serían broadcast, y es el patrón más
  frecuente. Las tiendas grandes concentran escrituras (hotspot) y la cardinalidad de `tiendaId` es baja
  (cientos o miles), lo que acaba en chunks *jumbo*.
- Se descarta mientras el id no lleve la tienda. Si el negocio exigiera aislamiento por región o por tienda
  (soberanía de datos), se usaría `{tiendaId: 1, _id: 1}` con zonas y la tienda viajaría en la ruta
  (`/tiendas/{t}/pedidos/{id}`).

### Antes de temporada alta (checklist)

1. Pruebas de carga (`loadtest/`) al doble del pico esperado; revisar p95/p99 y `opcounters` en Atlas.
2. Shardear **antes** del pico: el balanceo de chunks consume I/O. Con llave hashed los chunks iniciales
   ya nacen repartidos.
3. Elegir la shard key con calma: se puede cambiar con `reshardCollection` (5.0+), pero es costoso.
4. Change Streams del relay siguen funcionando sobre colecciones shardeadas (mongos combina los cambios de
   cada shard en orden de tiempo de clúster); el resume token sigue siendo uno.
5. Escalado automático de Atlas activado como red de seguridad, no como plan.
