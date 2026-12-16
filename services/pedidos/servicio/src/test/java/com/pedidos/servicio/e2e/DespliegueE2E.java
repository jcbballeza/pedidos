package com.pedidos.servicio.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.cloud.pubsub.v1.Publisher;
import com.google.cloud.pubsub.v1.SubscriptionAdminClient;
import com.google.cloud.pubsub.v1.stub.GrpcSubscriberStub;
import com.google.cloud.pubsub.v1.stub.SubscriberStub;
import com.google.cloud.pubsub.v1.stub.SubscriberStubSettings;
import com.google.protobuf.ByteString;
import com.google.pubsub.v1.AcknowledgeRequest;
import com.google.pubsub.v1.ModifyAckDeadlineRequest;
import com.google.pubsub.v1.PubsubMessage;
import com.google.pubsub.v1.PullRequest;
import com.google.pubsub.v1.ReceivedMessage;
import com.google.pubsub.v1.Subscription;
import com.google.pubsub.v1.SubscriptionName;
import com.google.pubsub.v1.TopicName;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

class DespliegueE2E {
  static final HttpClient CLIENTE = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  static final ObjectMapper JSON = new ObjectMapper();
  static final String TOPICO = "orders.events";
  static final String CUERPO = """
      {"clienteId":"c-e2e","tiendaId":"t-e2e","lineas":[{"sku":"E2E1","cantidad":1,"precioUnitario":10.00}]}""";

  static String env(String nombre) {
    return Optional.ofNullable(System.getenv(nombre)).map(String::trim).filter(v -> !v.isEmpty()).orElse(null);
  }

  static String sinBarraFinal(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  static HttpResponse<String> enviar(HttpRequest.Builder req) throws Exception {
    return CLIENTE.send(req.timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofString());
  }

  static JsonNode cuerpo(HttpResponse<String> r) throws Exception {
    return JSON.readTree(r.body());
  }

  static List<PubsubMessage> recibir(String suscripcion, Predicate<PubsubMessage> buscado, int esperados, Duration limite)
      throws Exception {
    var encontrados = new ArrayList<PubsubMessage>();
    try (SubscriberStub sub = GrpcSubscriberStub.create(SubscriberStubSettings.newBuilder().build())) {
      await().atMost(limite).pollInterval(Duration.ofSeconds(2)).until(() -> {
        var r = sub.pullCallable().call(PullRequest.newBuilder().setSubscription(suscripcion).setMaxMessages(50).build());
        var propios = new ArrayList<String>();
        var ajenos = new ArrayList<String>();
        for (ReceivedMessage m : r.getReceivedMessagesList()) {
          if (buscado.test(m.getMessage())) {
            encontrados.add(m.getMessage());
            propios.add(m.getAckId());
          } else {
            ajenos.add(m.getAckId());
          }
        }
        if (!propios.isEmpty())
          sub.acknowledgeCallable().call(AcknowledgeRequest.newBuilder().setSubscription(suscripcion).addAllAckIds(propios).build());
        if (!ajenos.isEmpty())
          sub.modifyAckDeadlineCallable().call(ModifyAckDeadlineRequest.newBuilder().setSubscription(suscripcion)
              .addAllAckIds(ajenos).setAckDeadlineSeconds(0).build());
        return encontrados.size() >= esperados;
      });
    }
    return encontrados;
  }

  @Nested
  @EnabledIfEnvironmentVariable(named = "ORDERS_URL", matches = ".+")
  @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
  class ApiDePedidos {
    final String base = sinBarraFinal(env("ORDERS_URL"));
    final String token = env("ORDERS_TOKEN");

    HttpRequest.Builder solicitud(String ruta) {
      var b = HttpRequest.newBuilder(URI.create(base + ruta)).header("Content-Type", "application/json");
      if (token != null) b.header("Authorization", "Bearer " + token);
      return b;
    }

    HttpResponse<String> crear(String clave) throws Exception {
      return enviar(solicitud("/pedidos").header("Idempotency-Key", clave)
          .POST(HttpRequest.BodyPublishers.ofString(CUERPO)));
    }

    HttpResponse<String> cambiar(String id, String ifMatch, String estado) throws Exception {
      return enviar(solicitud("/pedidos/" + id + "/estado").header("If-Match", ifMatch)
          .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"estado\":\"" + estado + "\"}")));
    }

    String pedidoNuevo() throws Exception {
      var r = crear("e2e-" + UUID.randomUUID());
      assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
      return cuerpo(r).get("id").asText();
    }

    @Test
    @Order(1)
    void health_responde_UP() throws Exception {
      var r = enviar(solicitud("/health").GET());
      assertThat(r.statusCode()).isEqualTo(200);
      assertThat(cuerpo(r).get("status").asText()).isEqualTo("UP");
    }

    @Test
    @Order(2)
    void la_misma_Idempotency_Key_devuelve_el_mismo_id() throws Exception {
      var clave = "e2e-" + UUID.randomUUID();
      var primero = crear(clave);
      var segundo = crear(clave);
      assertThat(primero.statusCode()).as(primero.body()).isEqualTo(201);
      assertThat(segundo.statusCode()).as(segundo.body()).isEqualTo(201);
      assertThat(primero.headers().firstValue("Idempotent-Replayed")).contains("false");
      assertThat(segundo.headers().firstValue("Idempotent-Replayed")).contains("true");
      assertThat(cuerpo(segundo).get("id").asText()).isEqualTo(cuerpo(primero).get("id").asText());
    }

    @Test
    @Order(3)
    void un_If_Match_viejo_da_409() throws Exception {
      var id = pedidoNuevo();
      var valido = cambiar(id, "\"1\"", "CONFIRMADO");
      assertThat(valido.statusCode()).as(valido.body()).isEqualTo(200);
      assertThat(valido.headers().firstValue("ETag")).contains("\"2\"");
      var viejo = cambiar(id, "\"1\"", "CANCELADO");
      assertThat(viejo.statusCode()).as(viejo.body()).isEqualTo(409);
      assertThat(cuerpo(viejo).get("codigo").asText()).isEqualTo("CONFLICTO_DE_VERSION");
    }

    @Test
    @Order(4)
    void saltar_de_CREADO_a_ENTREGADO_da_422() throws Exception {
      var id = pedidoNuevo();
      var r = cambiar(id, "\"1\"", "ENTREGADO");
      assertThat(r.statusCode()).as(r.body()).isEqualTo(422);
      assertThat(cuerpo(r).get("codigo").asText()).isEqualTo("TRANSICION_INVALIDA");
    }

    @Test
    @Order(5)
    @EnabledIfEnvironmentVariable(named = "GOOGLE_CLOUD_PROJECT", matches = ".+")
    void crear_y_cambiar_estado_publica_PedidoCreado_v1_y_EstadoCambiado_v2() throws Exception {
      var proyecto = env("GOOGLE_CLOUD_PROJECT");
      var suscripcion = SubscriptionName.of(proyecto, "e2e-" + UUID.randomUUID().toString().substring(0, 8));
      try (var admin = SubscriptionAdminClient.create()) {
        admin.createSubscription(Subscription.newBuilder().setName(suscripcion.toString())
            .setTopic(TopicName.of(proyecto, TOPICO).toString()).setEnableMessageOrdering(true)
            .setAckDeadlineSeconds(30).build());
        try {
          var id = pedidoNuevo();
          var cambio = cambiar(id, "\"1\"", "CONFIRMADO");
          assertThat(cambio.statusCode()).as(cambio.body()).isEqualTo(200);

          var mensajes = recibir(suscripcion.toString(), m -> m.getOrderingKey().equals(id), 2, Duration.ofMinutes(2));

          assertThat(mensajes).extracting(m -> m.getAttributesMap().get("tipo"))
              .containsExactly("PedidoCreado", "EstadoCambiado");
          assertThat(JSON.readTree(mensajes.get(0).getData().toStringUtf8()).get("version").asLong()).isEqualTo(1);
          var estadoCambiado = JSON.readTree(mensajes.get(1).getData().toStringUtf8());
          assertThat(estadoCambiado.get("version").asLong()).isEqualTo(2);
          assertThat(estadoCambiado.at("/datos/estadoNuevo").asText()).isEqualTo("CONFIRMADO");
        } finally {
          admin.deleteSubscription(suscripcion);
        }
      }
    }
  }

  @Nested
  @EnabledIfEnvironmentVariable(named = "GOOGLE_CLOUD_PROJECT", matches = ".+")
  @EnabledIfEnvironmentVariable(named = "E2E_DLQ", matches = "true")
  class ColaDeErrores {
    @Test
    void un_mensaje_malformado_termina_en_la_DLQ_del_consumidor_POS() throws Exception {
      var proyecto = env("GOOGLE_CLOUD_PROJECT");
      var marca = UUID.randomUUID().toString();
      var publisher = Publisher.newBuilder(TopicName.of(proyecto, TOPICO)).setEnableMessageOrdering(true).build();
      try {
        publisher.publish(PubsubMessage.newBuilder()
            .setData(ByteString.copyFromUtf8("esto no es json"))
            .setOrderingKey("e2e-" + marca)
            .putAttributes("tipo", "EstadoCambiado")
            .putAttributes("e2e", marca)
            .build()).get(30, TimeUnit.SECONDS);
      } finally {
        publisher.shutdown();
        publisher.awaitTermination(30, TimeUnit.SECONDS);
      }

      var enDlq = recibir(SubscriptionName.of(proyecto, "dlq-pos-revision").toString(),
          m -> marca.equals(m.getAttributesMap().get("e2e")), 1, Duration.ofMinutes(10));

      assertThat(enDlq).singleElement().satisfies(m -> {
        assertThat(m.getData().toStringUtf8()).isEqualTo("esto no es json");
        assertThat(m.getAttributesMap().get("CloudPubSubDeadLetterSourceSubscription")).endsWith("orders-pos");
      });
    }
  }

  @Nested
  @EnabledIfEnvironmentVariable(named = "API_URL", matches = ".+")
  class Apigee {
    final String base = sinBarraFinal(env("API_URL"));

    @Test
    void sin_api_key_da_401() throws Exception {
      var r = enviar(HttpRequest.newBuilder(URI.create(base + "/pedidos")).GET());
      assertThat(r.statusCode()).as(r.body()).isEqualTo(401);
    }

    @Test
    void con_api_key_invalida_da_401() throws Exception {
      var r = enviar(HttpRequest.newBuilder(URI.create(base + "/pedidos")).header("x-api-key", "no-existe-" + UUID.randomUUID()).GET());
      assertThat(r.statusCode()).as(r.body()).isEqualTo(401);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "API_KEY", matches = ".+")
    void con_api_key_valida_responde_200() throws Exception {
      var r = enviar(HttpRequest.newBuilder(URI.create(base + "/pedidos")).header("x-api-key", env("API_KEY")).GET());
      assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    }
  }

  @Nested
  @EnabledIfEnvironmentVariable(named = "WAF_URL", matches = ".+")
  class CloudArmor {
    final String base = sinBarraFinal(env("WAF_URL"));

    HttpResponse<String> buscarTienda(String valor) throws Exception {
      var b = HttpRequest.newBuilder(URI.create(base + "/pedidos?tiendaId=" + URLEncoder.encode(valor, StandardCharsets.UTF_8)));
      Optional.ofNullable(env("API_KEY")).ifPresent(k -> b.header("x-api-key", k));
      return enviar(b.GET());
    }

    @Test
    void inyeccion_sql_da_403() throws Exception {
      assertThat(buscarTienda("t-07' OR '1'='1' --").statusCode()).isEqualTo(403);
    }

    @Test
    void xss_da_403() throws Exception {
      assertThat(buscarTienda("<script>alert(1)</script>").statusCode()).isEqualTo(403);
    }
  }
}
