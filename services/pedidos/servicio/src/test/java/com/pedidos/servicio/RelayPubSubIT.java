package com.pedidos.servicio;

import static com.pedidos.servicio.adaptador.salida.mongo.Colecciones.OUTBOX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.api.gax.core.NoCredentialsProvider;
import com.google.api.gax.grpc.GrpcTransportChannel;
import com.google.api.gax.rpc.FixedTransportChannelProvider;
import com.google.cloud.pubsub.v1.SubscriptionAdminClient;
import com.google.cloud.pubsub.v1.SubscriptionAdminSettings;
import com.google.cloud.pubsub.v1.TopicAdminClient;
import com.google.cloud.pubsub.v1.TopicAdminSettings;
import com.google.cloud.pubsub.v1.stub.GrpcSubscriberStub;
import com.google.cloud.pubsub.v1.stub.SubscriberStubSettings;
import com.google.pubsub.v1.PubsubMessage;
import com.google.pubsub.v1.PullRequest;
import com.google.pubsub.v1.ReceivedMessage;
import com.google.pubsub.v1.Subscription;
import com.google.pubsub.v1.TopicName;
import com.pedidos.aplicacion.puerto.entrada.CambiarEstadoPedido;
import com.pedidos.aplicacion.puerto.entrada.CrearPedido;
import com.pedidos.dominio.pedido.EstadoPedido;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@ActiveProfiles("relay")

// Cierra el relay al terminar para que no publique datos de otras pruebas.
@org.springframework.test.annotation.DirtiesContext
@TestPropertySource(properties = "pedidos.relay.barrido-ms=1000")
class RelayPubSubIT extends ContenedoresIT {
  static ManagedChannel canal;
  static FixedTransportChannelProvider transporte;
  static final String SUSCRIPCION = "projects/" + PROYECTO + "/subscriptions/prueba";

  @Autowired CrearPedido crearPedido;
  @Autowired CambiarEstadoPedido cambiarEstado;
  @Autowired MongoTemplate mongo;
  @Autowired ObjectMapper json;

  @BeforeAll
  static void crearTopicoYSuscripcion() throws Exception {
    canal = ManagedChannelBuilder.forTarget(PUBSUB.getEmulatorEndpoint()).usePlaintext().build();
    transporte = FixedTransportChannelProvider.create(GrpcTransportChannel.create(canal));
    var credenciales = NoCredentialsProvider.create();
    try (var topicos = TopicAdminClient.create(TopicAdminSettings.newBuilder()
            .setTransportChannelProvider(transporte).setCredentialsProvider(credenciales).build());
        var subs = SubscriptionAdminClient.create(SubscriptionAdminSettings.newBuilder()
            .setTransportChannelProvider(transporte).setCredentialsProvider(credenciales).build())) {
      var topico = TopicName.of(PROYECTO, "orders.events");
      topicos.createTopic(topico);
      subs.createSubscription(Subscription.newBuilder().setName(SUSCRIPCION).setTopic(topico.toString())
          .setEnableMessageOrdering(true).setAckDeadlineSeconds(10).build());
    }
  }

  @AfterAll
  static void cerrar() {
    canal.shutdownNow();
  }

  List<PubsubMessage> recibir(String claveDeOrden, int esperados) throws Exception {
    var recibidos = new ArrayList<PubsubMessage>();
    try (var sub = GrpcSubscriberStub.create(SubscriberStubSettings.newBuilder()
        .setTransportChannelProvider(transporte).setCredentialsProvider(NoCredentialsProvider.create()).build())) {
      await().atMost(Duration.ofSeconds(30)).until(() -> {
        var r = sub.pullCallable().call(PullRequest.newBuilder().setSubscription(SUSCRIPCION).setMaxMessages(10).build());
        r.getReceivedMessagesList().stream().map(ReceivedMessage::getMessage)
            .filter(m -> m.getOrderingKey().equals(claveDeOrden)).forEach(recibidos::add);
        if (!r.getReceivedMessagesList().isEmpty())
          sub.acknowledgeCallable().call(com.google.pubsub.v1.AcknowledgeRequest.newBuilder().setSubscription(SUSCRIPCION)
              .addAllAckIds(r.getReceivedMessagesList().stream().map(ReceivedMessage::getAckId).toList()).build());
        return recibidos.size() >= esperados;
      });
    }
    return recibidos;
  }

  @Test
  void publica_PedidoCreado_y_EstadoCambiado_en_orden_y_marca_el_outbox() throws Exception {
    var pedido = crearPedido.crear(new CrearPedido.Comando("relay-0001", "c-1", "t-1", "MXN",
        List.of(new CrearPedido.Linea("A1", 1, "10.00")))).pedido();
    cambiarEstado.cambiar(new CambiarEstadoPedido.Comando(pedido.id(), EstadoPedido.CONFIRMADO, 1));

    var mensajes = recibir(pedido.id().toString(), 2);

    assertThat(mensajes).extracting(m -> m.getAttributesMap().get("tipo")).containsExactly("PedidoCreado", "EstadoCambiado");
    var pedidoCreado = json.readTree(mensajes.get(0).getData().toStringUtf8());
    assertThat(pedidoCreado.get("version").asLong()).isEqualTo(1);
    var estadoCambiado = json.readTree(mensajes.get(1).getData().toStringUtf8());
    assertThat(estadoCambiado.get("version").asLong()).isEqualTo(2);
    assertThat(estadoCambiado.at("/datos/estadoAnterior").asText()).isEqualTo("CREADO");
    assertThat(estadoCambiado.at("/datos/estadoNuevo").asText()).isEqualTo("CONFIRMADO");

    await().atMost(Duration.ofSeconds(10)).until(() ->
        mongo.getCollection(OUTBOX).countDocuments(new Document("pedidoId", pedido.id().toString()).append("publicadoEn", null)) == 0);
  }

  @Test
  void si_el_stream_no_vio_un_evento_anterior_lo_publica_antes_que_el_siguiente() throws Exception {
    var pedidoId = UUID.randomUUID().toString();
    var outbox = mongo.getCollection(OUTBOX);
    outbox.insertOne(evento(pedidoId, "PedidoCreado", 1).append("publicadoEn", new Date()));
    Thread.sleep(500);
    outbox.updateOne(new Document("pedidoId", pedidoId).append("version", 1),
        new Document("$set", new Document("publicadoEn", null)));
    outbox.insertOne(evento(pedidoId, "EstadoCambiado", 2).append("publicadoEn", null));

    var mensajes = recibir(pedidoId, 2);

    assertThat(mensajes).extracting(m -> m.getAttributesMap().get("tipo")).containsExactly("PedidoCreado", "EstadoCambiado");
  }

  private static Document evento(String pedidoId, String tipo, long version) {
    return new Document("_id", UUID.randomUUID().toString()).append("tipo", tipo).append("pedidoId", pedidoId)
        .append("version", version).append("payload", "{}").append("creadoEn", new Date());
  }
}
