package com.pedidos.pos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pedidos.pos.adaptador.salida.mongo.RegistroMongo;
import com.pedidos.pos.aplicacion.SistemaPos;
import com.pedidos.pos.dominio.CambioDeEstadoRecibido;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest
@AutoConfigureMockMvc
class ConsumidorPosIT {
  static final MongoDBContainer MONGO = new MongoDBContainer(DockerImageName.parse("mongo:7.0"));

  static {
    MONGO.start();
  }

  @DynamicPropertySource
  static void propiedades(DynamicPropertyRegistry r) {
    r.add("spring.data.mongodb.uri", () -> MONGO.getReplicaSetUrl("pos_adapter"));
  }

  static class PosDePrueba implements SistemaPos {
    final List<CambioDeEstadoRecibido> recibidos = new CopyOnWriteArrayList<>();
    volatile boolean caido;

    public void actualizarEstado(CambioDeEstadoRecibido c) throws PosNoDisponible {
      if (caido) throw new PosNoDisponible("sin respuesta", null);
      recibidos.add(c);
    }
  }

  @TestConfiguration
  static class Pruebas {
    @Bean
    @Primary
    PosDePrueba posDePrueba() {
      return new PosDePrueba();
    }
  }

  @Autowired MockMvc http;
  @Autowired MongoTemplate mongo;
  @Autowired ObjectMapper json;
  @Autowired PosDePrueba pos;

  @BeforeEach
  void limpiar() {
    mongo.getCollection(RegistroMongo.PROCESADOS).deleteMany(new Document());
    mongo.getCollection(RegistroMongo.VERSIONES).deleteMany(new Document());
    pos.recibidos.clear();
    pos.caido = false;
  }

  ObjectNode ejemplo(String tipo) throws Exception {
    return (ObjectNode) json.readTree(Files.readString(Path.of("../../../contracts/ejemplos/" + tipo + ".json")));
  }

  ObjectNode estadoCambiado(String pedidoId, long version, String anterior, String nuevo) throws Exception {
    var e = ejemplo("EstadoCambiado");
    e.put("eventoId", UUID.randomUUID().toString()).put("pedidoId", pedidoId).put("version", version);
    ((ObjectNode) e.get("datos")).put("estadoAnterior", anterior).put("estadoNuevo", nuevo);
    return e;
  }

  ResultActions empujar(String datosCrudos, int intento) throws Exception {
    var sobre = Map.of(
        "message", Map.of(
            "data", Base64.getEncoder().encodeToString(datosCrudos.getBytes(StandardCharsets.UTF_8)),
            "attributes", Map.of(),
            "messageId", "m-" + UUID.randomUUID()),
        "subscription", "projects/p/subscriptions/orders-pos",
        "deliveryAttempt", intento);
    return http.perform(post("/pubsub").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(sobre)));
  }

  ResultActions empujar(ObjectNode evento) throws Exception {
    return empujar(json.writeValueAsString(evento), 1);
  }

  @Test
  void aplica_el_cambio_y_registra_evento_y_version() throws Exception {
    var pedido = UUID.randomUUID().toString();
    var e = estadoCambiado(pedido, 2, "CREADO", "CONFIRMADO");
    empujar(e).andExpect(status().isNoContent());
    assertThat(pos.recibidos).singleElement().satisfies(c -> {
      assertThat(c.eventoId()).isEqualTo(e.get("eventoId").asText());
      assertThat(c.estadoNuevo()).isEqualTo("CONFIRMADO");
    });
    assertThat(mongo.getCollection(RegistroMongo.PROCESADOS).countDocuments()).isEqualTo(1);
    assertThat(mongo.getCollection(RegistroMongo.VERSIONES).find().first().get("version", Number.class).longValue()).isEqualTo(2);
  }

  @Test
  void una_redelivery_del_mismo_mensaje_no_vuelve_a_llegar_al_pos() throws Exception {
    var e = estadoCambiado(UUID.randomUUID().toString(), 2, "CREADO", "CONFIRMADO");
    empujar(e).andExpect(status().isNoContent());
    empujar(e).andExpect(status().isNoContent());
    assertThat(pos.recibidos).hasSize(1);
  }

  @Test
  void un_evento_viejo_que_llega_tarde_no_pisa_al_nuevo() throws Exception {
    var pedido = UUID.randomUUID().toString();
    empujar(estadoCambiado(pedido, 3, "CONFIRMADO", "EN_PREPARACION")).andExpect(status().isNoContent());
    empujar(estadoCambiado(pedido, 2, "CREADO", "CONFIRMADO")).andExpect(status().isNoContent());
    assertThat(pos.recibidos).extracting(CambioDeEstadoRecibido::estadoNuevo).containsExactly("EN_PREPARACION");
    assertThat(mongo.getCollection(RegistroMongo.VERSIONES).find().first().get("version", Number.class).longValue()).isEqualTo(3);
  }

  @Test
  void pos_caido_responde_503_sin_registrar_y_el_reintento_entra() throws Exception {
    var e = estadoCambiado(UUID.randomUUID().toString(), 2, "CREADO", "CONFIRMADO");
    pos.caido = true;
    empujar(json.writeValueAsString(e), 1).andExpect(status().isServiceUnavailable());
    assertThat(mongo.getCollection(RegistroMongo.PROCESADOS).countDocuments()).isZero();
    pos.caido = false;
    empujar(json.writeValueAsString(e), 2).andExpect(status().isNoContent());
    assertThat(pos.recibidos).hasSize(1);
  }

  @Test
  void mensaje_fuera_de_contrato_responde_400_para_que_acabe_en_la_cola_de_errores() throws Exception {
    empujar("no es json", 1).andExpect(status().isBadRequest());
    var sinTienda = estadoCambiado(UUID.randomUUID().toString(), 2, "CREADO", "CONFIRMADO");
    ((ObjectNode) sinTienda.get("datos")).remove("tiendaId");
    empujar(sinTienda).andExpect(status().isBadRequest());
    var esquemaFuturo = estadoCambiado(UUID.randomUUID().toString(), 2, "CREADO", "CONFIRMADO").put("versionEsquema", 2);
    empujar(esquemaFuturo).andExpect(status().isBadRequest());
    http.perform(post("/pubsub").contentType(MediaType.APPLICATION_JSON).content("{\"message\":{}}"))
        .andExpect(status().isBadRequest());
    assertThat(pos.recibidos).isEmpty();
  }

  @Test
  void campos_nuevos_del_productor_no_rompen_al_consumidor() throws Exception {
    var e = estadoCambiado(UUID.randomUUID().toString(), 2, "CREADO", "CONFIRMADO").put("campoNuevo", "x");
    empujar(e).andExpect(status().isNoContent());
    assertThat(pos.recibidos).hasSize(1);
  }

  @Test
  void otros_tipos_de_evento_se_reconocen_sin_tocar_el_pos() throws Exception {
    empujar(ejemplo("PedidoCreado")).andExpect(status().isNoContent());
    assertThat(pos.recibidos).isEmpty();
  }
}
