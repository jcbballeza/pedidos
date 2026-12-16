package com.pedidos.pos.adaptador.salida.mongo;

import static com.mongodb.client.model.Filters.eq;

import com.mongodb.DuplicateKeyException;
import com.mongodb.ErrorCategory;
import com.mongodb.MongoException;
import com.mongodb.MongoWriteException;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.model.Updates;
import com.pedidos.pos.aplicacion.RegistroDeEventos;
import com.pedidos.pos.dominio.CambioDeEstadoRecibido;
import java.time.Clock;
import java.util.Date;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;
import org.bson.Document;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class RegistroMongo implements RegistroDeEventos {
  public static final String PROCESADOS = "eventos_procesados";
  public static final String VERSIONES = "versiones_pedido";
  private static final int INTENTOS_TRANSACCION = 3;

  private final MongoTemplate mongo;
  private final TransactionTemplate transaccion;
  private final Clock reloj;

  public RegistroMongo(MongoTemplate mongo, TransactionTemplate transaccion, Clock reloj) {
    this.mongo = mongo;
    this.transaccion = transaccion;
    this.reloj = reloj;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void crearIndices() {
    mongo.getCollection(PROCESADOS).createIndex(Indexes.ascending("procesadoEn"),
        new IndexOptions().name("ttl_7d").expireAfter(7L, TimeUnit.DAYS));
    mongo.getCollection(VERSIONES).createIndex(Indexes.ascending("actualizadoEn"),
        new IndexOptions().name("ttl_90d").expireAfter(90L, TimeUnit.DAYS));
  }

  @Override
  public boolean yaProcesado(String eventoId) {
    return mongo.getCollection(PROCESADOS).find(eq("_id", eventoId)).first() != null;
  }

  @Override
  public OptionalLong versionAplicada(String pedidoId) {
    var doc = mongo.getCollection(VERSIONES).find(eq("_id", pedidoId)).first();
    return doc == null ? OptionalLong.empty() : OptionalLong.of(doc.get("version", Number.class).longValue());
  }

  @Override
  public boolean confirmar(CambioDeEstadoRecibido cambio) {
    for (int intento = 1; ; intento++) {
      try {
        return Boolean.TRUE.equals(transaccion.execute(estado -> {
          var ahora = Date.from(reloj.instant());
          mongo.getCollection(PROCESADOS).insertOne(new Document("_id", cambio.eventoId())
              .append("pedidoId", cambio.pedidoId()).append("version", cambio.version())
              .append("procesadoEn", ahora));

          mongo.getCollection(VERSIONES).updateOne(eq("_id", cambio.pedidoId()),
              // $max: la versión nunca baja.
              Updates.combine(Updates.max("version", cambio.version()), Updates.set("actualizadoEn", ahora)),
              new UpdateOptions().upsert(true));
          return true;
        }));
      } catch (RuntimeException e) {
        if (esLlaveDuplicada(e)) return false;
        if (intento < INTENTOS_TRANSACCION && esTransitoria(e)) continue;
        throw e;
      }
    }
  }

  private static boolean esLlaveDuplicada(Throwable e) {
    for (var t = e; t != null; t = t.getCause()) {
      if (t instanceof DuplicateKeyException || t instanceof org.springframework.dao.DuplicateKeyException) return true;
      if (t instanceof MongoWriteException w && w.getError().getCategory() == ErrorCategory.DUPLICATE_KEY) return true;
    }
    return false;
  }

  private static boolean esTransitoria(Throwable e) {
    for (var t = e; t != null; t = t.getCause()) {
      if (t instanceof MongoException m && m.hasErrorLabel(MongoException.TRANSIENT_TRANSACTION_ERROR_LABEL)) return true;
    }
    return false;
  }
}
