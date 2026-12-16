package com.pedidos.servicio.adaptador.salida.mongo;

import static com.pedidos.servicio.adaptador.salida.mongo.Colecciones.*;

import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

@Component
public class IndicesMongo {
  private final MongoTemplate mongo;

  public IndicesMongo(MongoTemplate mongo) {
    this.mongo = mongo;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void crear() {
    for (var c : new String[] {PEDIDOS, OUTBOX, IDEMPOTENCIA, RELAY})
      if (!mongo.collectionExists(c)) mongo.createCollection(c);

    var pedidos = mongo.getCollection(PEDIDOS);

    for (var anterior : new String[] {"tienda_creado", "tienda_estado_creado"})
      if (pedidos.listIndexes().map(i -> i.getString("name")).into(new java.util.ArrayList<>()).contains(anterior))
        pedidos.dropIndex(anterior);

    pedidos.createIndex(Indexes.compoundIndex(Indexes.descending("creadoEn"), Indexes.descending("_id")),
        new IndexOptions().name("creado_id"));
    pedidos.createIndex(Indexes.compoundIndex(Indexes.ascending("tiendaId"), Indexes.descending("creadoEn"), Indexes.descending("_id")),
        new IndexOptions().name("tienda_creado_id"));
    pedidos.createIndex(Indexes.compoundIndex(Indexes.ascending("tiendaId"), Indexes.ascending("estado"),
            Indexes.descending("creadoEn"), Indexes.descending("_id")),
        new IndexOptions().name("tienda_estado_creado_id"));
    pedidos.createIndex(Indexes.compoundIndex(Indexes.ascending("estado"), Indexes.descending("creadoEn"), Indexes.descending("_id")),
        new IndexOptions().name("estado_creado_id"));

    pedidos.createIndex(Indexes.compoundIndex(Indexes.ascending("clienteId"), Indexes.descending("creadoEn")),
        new IndexOptions().name("cliente_creado"));

    var outbox = mongo.getCollection(OUTBOX);

    outbox.createIndex(Indexes.compoundIndex(Indexes.ascending("publicadoEn"), Indexes.ascending("creadoEn")),
        new IndexOptions().name("pendientes"));

    outbox.createIndex(Indexes.compoundIndex(Indexes.ascending("pedidoId"), Indexes.ascending("version")),
        new IndexOptions().name("pedido_version"));

    outbox.createIndex(Indexes.ascending("publicadoEn"),
        new IndexOptions().name("ttl_publicados").expireAfter(7L, TimeUnit.DAYS));

    mongo.getCollection(IDEMPOTENCIA).createIndex(Indexes.ascending("creadoEn"),
        new IndexOptions().name("ttl_24h").expireAfter(24L, TimeUnit.HOURS));
  }
}
