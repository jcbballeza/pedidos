package com.pedidos.servicio.adaptador.salida.pubsub;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.pedidos.servicio.adaptador.salida.mongo.Colecciones.OUTBOX;
import static com.pedidos.servicio.adaptador.salida.mongo.Colecciones.RELAY;

import com.mongodb.MongoCommandException;
import com.mongodb.client.model.Aggregates;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.Updates;
import com.mongodb.client.model.changestream.ChangeStreamDocument;
import com.mongodb.client.model.changestream.FullDocument;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.pedidos.servicio.adaptador.mensajeria.Trazas;
import io.micrometer.tracing.Span;
import org.bson.BsonDocument;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "pedidos.relay", name = "habilitado", havingValue = "true")
public class RelayDeOutbox {
  private static final Logger log = LoggerFactory.getLogger(RelayDeOutbox.class);
  private static final int HISTORIA_PERDIDA = 286;

  private final MongoTemplate mongo;
  private final PublicadorPubSub publicador;
  private final Trazas trazas;
  // Un solo hilo para publicar en orden.
  private final ExecutorService unSoloHilo = Executors.newSingleThreadExecutor(r -> new Thread(r, "relay-publicador"));
  private final Set<String> pedidosConError = new HashSet<>();
  private volatile boolean activo = true;

  public RelayDeOutbox(MongoTemplate mongo, PublicadorPubSub publicador, Trazas trazas) {
    this.mongo = mongo;
    this.publicador = publicador;
    this.trazas = trazas;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void iniciar() {
    enOrden(this::barrer);
    Thread.ofPlatform().name("relay-change-stream").daemon().start(this::escucharSinFin);
  }

  // Respaldo por si el change stream se pierde algún evento.
  @Scheduled(fixedDelayString = "${pedidos.relay.barrido-ms}", initialDelayString = "${pedidos.relay.barrido-ms}")
  public void barridoPeriodico() {
    enOrden(this::barrer);
  }

  private void escucharSinFin() {
    while (activo) {
      try {
        escuchar();
      } catch (MongoCommandException e) {
        log.atError().addKeyValue("codigo", e.getErrorCode()).log("change stream: {}", e.getMessage());
        if (e.getErrorCode() == HISTORIA_PERDIDA) mongo.getCollection(RELAY).deleteOne(eq("_id", "outbox"));
        dormir(2000);
      } catch (RuntimeException e) {
        log.error("change stream: {}", e.getMessage());
        dormir(2000);
      }
    }
  }

  private void escuchar() {
    var guardado = mongo.getCollection(RELAY).find(eq("_id", "outbox")).first();
    var stream = mongo.getCollection(OUTBOX)
        .watch(List.of(Aggregates.match(Filters.eq("operationType", "insert"))))
        .fullDocument(FullDocument.DEFAULT);
    if (guardado != null && guardado.get("token") != null) {
      stream = stream.resumeAfter(BsonDocument.parse(guardado.get("token", Document.class).toJson()));
      log.info("retomando change stream");
    } else {
      log.info("change stream nuevo");
    }
    try (var cursor = stream.cursor()) {
      while (activo && cursor.hasNext()) {
        var cambio = cursor.next();
        enOrden(() -> alInsertar(cambio));
      }
    }
  }

  private void alInsertar(ChangeStreamDocument<Document> cambio) {
    var doc = cambio.getFullDocument();
    if (doc != null && !pedidosConError.contains(doc.getString("pedidoId"))) publicarPendientesDe(doc.getString("pedidoId"));
    var token = Document.parse(cambio.getResumeToken().toJson());
    mongo.getCollection(RELAY).replaceOne(eq("_id", "outbox"),
        new Document("_id", "outbox").append("token", token).append("en", new Date()),
        new ReplaceOptions().upsert(true));
  }

  private void publicarPendientesDe(String pedidoId) {
    var pendientes = mongo.getCollection(OUTBOX).find(and(eq("pedidoId", pedidoId), eq("publicadoEn", null)))
        .sort(Sorts.ascending("version")).into(new ArrayList<>());
    for (var pendiente : pendientes) {
      if (!publicar(pendiente, "stream")) return;
    }
  }

  private void barrer() {
    var pendientes = mongo.getCollection(OUTBOX).find(eq("publicadoEn", null))
        .sort(Sorts.ascending("creadoEn", "version")).limit(500).into(new ArrayList<>());
    var fallidos = new HashSet<String>();
    for (var doc : pendientes) {
      var pedido = doc.getString("pedidoId");
      // No publicar eventos de un pedido que tiene uno atorado.
      if (fallidos.contains(pedido)) continue;
      if (!publicar(doc, "barrido")) fallidos.add(pedido);
    }
    pedidosConError.retainAll(fallidos);
  }

  private boolean publicar(Document doc, String via) {
    var pedidoId = doc.getString("pedidoId");
    var span = trazas.iniciar("orders.events publicar", trazaDe(doc), Span.Kind.PRODUCER)
        .tag("messaging.system", "gcp_pubsub").tag("messaging.destination.name", "orders.events")
        .tag("pedidoId", pedidoId).tag("tipo", doc.getString("tipo")).tag("via", via);
    try (var alcance = trazas.activar(span)) {
      var atributos = new HashMap<String, String>(trazas.contextoActual());
      atributos.put("eventoId", doc.getString("_id"));
      atributos.put("tipo", doc.getString("tipo"));
      atributos.put("pedidoId", pedidoId);
      atributos.put("version", String.valueOf(doc.get("version")));
      publicador.publicar(doc.getString("payload"), pedidoId, atributos);
      mongo.getCollection(OUTBOX).updateOne(eq("_id", doc.get("_id")), Updates.set("publicadoEn", new Date()));
      log.atInfo().addKeyValue("via", via).addKeyValue("eventoId", doc.getString("_id"))
          .addKeyValue("pedidoId", pedidoId).addKeyValue("tipo", doc.getString("tipo"))
          .addKeyValue("lagMs", System.currentTimeMillis() - doc.getDate("creadoEn").getTime())
          .log("evento publicado");
      return true;
    } catch (Exception e) {
      span.error(e);
      pedidosConError.add(pedidoId);
      log.atError().setCause(e).addKeyValue("eventoId", doc.get("_id")).addKeyValue("pedidoId", pedidoId)
          .addKeyValue("error", e.toString()).log("no se pudo publicar");
      return false;
    } finally {
      span.end();
    }
  }

  private static Map<String, String> trazaDe(Document doc) {
    var traza = doc.get("traza", Document.class);
    var padre = new HashMap<String, String>();
    if (traza != null) traza.forEach((k, v) -> padre.put(k, String.valueOf(v)));
    return padre;
  }

  private void enOrden(Runnable tarea) {
    try {
      unSoloHilo.submit(tarea).get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception e) {
      log.error("relay: {}", e.getMessage());
    }
  }

  private static void dormir(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @jakarta.annotation.PreDestroy
  void detener() {
    activo = false;
    unSoloHilo.shutdown();
  }
}
