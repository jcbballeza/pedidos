package com.pedidos.servicio;

import static com.pedidos.servicio.adaptador.salida.mongo.Colecciones.OUTBOX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.api.gax.core.NoCredentialsProvider;
import com.google.api.gax.grpc.GrpcTransportChannel;
import com.google.api.gax.rpc.AlreadyExistsException;
import com.google.api.gax.rpc.FixedTransportChannelProvider;
import com.google.cloud.pubsub.v1.SubscriptionAdminClient;
import com.google.cloud.pubsub.v1.SubscriptionAdminSettings;
import com.google.cloud.pubsub.v1.TopicAdminClient;
import com.google.cloud.pubsub.v1.TopicAdminSettings;
import com.google.cloud.pubsub.v1.stub.GrpcSubscriberStub;
import com.google.cloud.pubsub.v1.stub.SubscriberStubSettings;
import com.google.pubsub.v1.AcknowledgeRequest;
import com.google.pubsub.v1.PubsubMessage;
import com.google.pubsub.v1.PullRequest;
import com.google.pubsub.v1.ReceivedMessage;
import com.google.pubsub.v1.Subscription;
import com.google.pubsub.v1.TopicName;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@AutoConfigureMockMvc
@AutoConfigureObservability
@DirtiesContext
@TestPropertySource(properties = {"pedidos.relay.habilitado=true", "pedidos.relay.barrido-ms=1000"})
class FlujoHttpPubSubIT extends ContenedoresIT {
  static final String CUERPO = """
      {"clienteId":"c-200","tiendaId":"t-08","lineas":[{"sku":"B2","cantidad":1,"precioUnitario":120.00}]}""";
  static final String SUSCRIPCION = "projects/" + PROYECTO + "/subscriptions/flujo-http";

  static ManagedChannel canal;
  static FixedTransportChannelProvider transporte;

  @Autowired MockMvc http;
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
      try {
        topicos.createTopic(topico);
      } catch (AlreadyExistsException yaExiste) {
      }
      subs.createSubscription(Subscription.newBuilder().setName(SUSCRIPCION).setTopic(topico.toString())
          .setEnableMessageOrdering(true).setAckDeadlineSeconds(10).build());
    }
  }

  @AfterAll
  static void cerrar() {
    canal.shutdownNow();
  }

  ResultActions crear(String clave) throws Exception {
    return http.perform(post("/pedidos").header("Idempotency-Key", clave)
        .contentType(MediaType.APPLICATION_JSON).content(CUERPO));
  }

  ResultActions cambiar(String id, String ifMatch, String estado) throws Exception {
    return http.perform(patch("/pedidos/" + id + "/estado").header("If-Match", ifMatch)
        .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"" + estado + "\"}"));
  }

  String idDe(ResultActions r) throws Exception {
    return json.readTree(r.andReturn().getResponse().getContentAsString()).get("id").asText();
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
          sub.acknowledgeCallable().call(AcknowledgeRequest.newBuilder().setSubscription(SUSCRIPCION)
              .addAllAckIds(r.getReceivedMessagesList().stream().map(ReceivedMessage::getAckId).toList()).build());
        return recibidos.size() >= esperados;
      });
    }
    return recibidos;
  }

  @Test
  void idempotencia_conflicto_y_salto_invalido_por_http_solo_publican_PedidoCreado_v1_y_EstadoCambiado_v2() throws Exception {
    var clave = "flujo-" + UUID.randomUUID();
    var id = idDe(crear(clave).andExpect(status().isCreated()).andExpect(header().string("Idempotent-Replayed", "false")));
    crear(clave).andExpect(status().isCreated())
        .andExpect(header().string("Idempotent-Replayed", "true"))
        .andExpect(jsonPath("$.id").value(id));

    cambiar(id, "\"1\"", "ENTREGADO").andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.codigo").value("TRANSICION_INVALIDA"));
    cambiar(id, "\"1\"", "CONFIRMADO").andExpect(status().isOk()).andExpect(header().string("ETag", "\"2\""));
    cambiar(id, "\"1\"", "CANCELADO").andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("CONFLICTO_DE_VERSION"));

    var mensajes = recibir(id, 2);

    assertThat(mensajes).extracting(m -> m.getAttributesMap().get("tipo"))
        .containsExactly("PedidoCreado", "EstadoCambiado");
    var pedidoCreado = json.readTree(mensajes.get(0).getData().toStringUtf8());
    var estadoCambiado = json.readTree(mensajes.get(1).getData().toStringUtf8());
    assertThat(pedidoCreado.get("pedidoId").asText()).isEqualTo(id);
    assertThat(pedidoCreado.get("version").asLong()).isEqualTo(1);
    assertThat(estadoCambiado.get("version").asLong()).isEqualTo(2);
    assertThat(estadoCambiado.at("/datos/estadoAnterior").asText()).isEqualTo("CREADO");
    assertThat(estadoCambiado.at("/datos/estadoNuevo").asText()).isEqualTo("CONFIRMADO");

    await().atMost(Duration.ofSeconds(10)).until(() ->
        mongo.getCollection(OUTBOX).countDocuments(new Document("pedidoId", id).append("publicadoEn", null)) == 0);
    assertThat(mongo.getCollection(OUTBOX).countDocuments(new Document("pedidoId", id))).isEqualTo(2);

    var trazaDelOutbox = mongo.getCollection(OUTBOX).find(new Document("pedidoId", id).append("tipo", "PedidoCreado"))
        .first().get("traza", Document.class).getString("traceparent");
    assertThat(trazaDelOutbox).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-0[01]");
    assertThat(mensajes).allSatisfy(m -> assertThat(m.getAttributesMap().get("traceparent"))
        .matches("00-[0-9a-f]{32}-[0-9a-f]{16}-0[01]"));
    assertThat(mensajes.get(0).getAttributesMap().get("traceparent").split("-")[1])
        .isEqualTo(trazaDelOutbox.split("-")[1]);
  }
}
