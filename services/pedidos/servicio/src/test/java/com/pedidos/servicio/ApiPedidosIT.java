package com.pedidos.servicio;

import static com.pedidos.servicio.adaptador.salida.mongo.Colecciones.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@AutoConfigureMockMvc
class ApiPedidosIT extends ContenedoresIT {
  static final String CUERPO = """
      {"clienteId":"c-100","tiendaId":"t-07","lineas":[{"sku":"A1","cantidad":2,"precioUnitario":349.50}]}""";

  @Autowired MockMvc http;
  @Autowired MongoTemplate mongo;
  @Autowired ObjectMapper json;

  @BeforeEach
  void limpiar() {
    for (var c : new String[] {PEDIDOS, OUTBOX, IDEMPOTENCIA}) mongo.getCollection(c).deleteMany(new Document());
  }

  ResultActions crear(String clave, String cuerpo) throws Exception {
    return http.perform(post("/pedidos").header("Idempotency-Key", clave)
        .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
  }

  String idDe(ResultActions r) throws Exception {
    return json.readTree(r.andReturn().getResponse().getContentAsString()).get("id").asText();
  }

  ResultActions cambiar(String id, String ifMatch, String estado) throws Exception {
    var req = patch("/pedidos/" + id + "/estado").contentType(MediaType.APPLICATION_JSON)
        .content("{\"estado\":\"" + estado + "\"}");
    if (ifMatch != null) req.header("If-Match", ifMatch);
    return http.perform(req);
  }

  @Test
  void crear_responde_201_con_ETag_y_deja_un_evento_PedidoCreado_en_el_outbox() throws Exception {
    var r = crear("prueba-0001", CUERPO).andExpect(status().isCreated())
        .andExpect(header().string("ETag", "\"1\""))
        .andExpect(header().string("Idempotent-Replayed", "false"))
        .andExpect(jsonPath("$.estado").value("CREADO"))
        .andExpect(jsonPath("$.total.monto").value("699.00"));
    var id = idDe(r);
    var outbox = mongo.getCollection(OUTBOX).find().into(new java.util.ArrayList<>());
    assertThat(outbox).singleElement().satisfies(e -> {
      assertThat(e.getString("tipo")).isEqualTo("PedidoCreado");
      assertThat(e.getString("pedidoId")).isEqualTo(id);
      assertThat(e.get("publicadoEn")).isNull();
      assertThat(e.getString("payload")).contains("\"tipo\":\"PedidoCreado\"", "\"monto\":\"699.00\"");
    });
  }

  @Test
  void reintento_con_la_misma_llave_devuelve_el_mismo_pedido_sin_duplicar() throws Exception {
    var id = idDe(crear("prueba-0001", CUERPO));
    crear("prueba-0001", CUERPO).andExpect(status().isCreated())
        .andExpect(header().string("Idempotent-Replayed", "true"))
        .andExpect(jsonPath("$.id").value(id));
    assertThat(mongo.getCollection(PEDIDOS).countDocuments()).isEqualTo(1);
    assertThat(mongo.getCollection(OUTBOX).countDocuments()).isEqualTo(1);
  }

  @Test
  void la_misma_llave_con_otro_cuerpo_da_422() throws Exception {
    crear("prueba-0001", CUERPO);
    crear("prueba-0001", CUERPO.replace("\"cantidad\":2", "\"cantidad\":3"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.codigo").value("IDEMPOTENCY_KEY_REUTILIZADA"));
  }

  @Test
  void sin_Idempotency_Key_da_400() throws Exception {
    http.perform(post("/pedidos").contentType(MediaType.APPLICATION_JSON).content(CUERPO))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("IDEMPOTENCY_KEY_INVALIDA"));
  }

  @Test
  void cambio_valido_200_y_version_vieja_409_sin_evento_extra() throws Exception {
    var id = idDe(crear("prueba-0001", CUERPO));
    cambiar(id, "\"1\"", "CONFIRMADO").andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"2\"")).andExpect(jsonPath("$.version").value(2));
    cambiar(id, "\"1\"", "CANCELADO").andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("CONFLICTO_DE_VERSION"))
        .andExpect(jsonPath("$.versionActual").value(2));
    assertThat(mongo.getCollection(OUTBOX).countDocuments()).isEqualTo(2);
  }

  @Test
  void salto_invalido_422_y_sin_If_Match_428() throws Exception {
    var id = idDe(crear("prueba-0001", CUERPO));
    cambiar(id, "1", "ENTREGADO").andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.codigo").value("TRANSICION_INVALIDA"));
    cambiar(id, null, "CONFIRMADO").andExpect(status().is(428));
    assertThat(mongo.getCollection(OUTBOX).countDocuments()).isEqualTo(1);
  }

  @Test
  void validacion_de_entrada() throws Exception {
    crear("prueba-0002", "{\"clienteId\":\"c-100\",\"tiendaId\":\"t-07\",\"lineas\":[]}")
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errores[0].campo").value("lineas"));
    crear("prueba-0003", CUERPO.replace("349.50", "349.555")).andExpect(status().isBadRequest());
    crear("prueba-0004", CUERPO.replace("\"c-100\"", "\"c-100\",\"estado\":\"ENTREGADO\""))
        .andExpect(status().isBadRequest());
    crear("prueba-0005", CUERPO.replace("A1", "A1<script>")).andExpect(status().isBadRequest());
    http.perform(get("/pedidos/no-es-uuid")).andExpect(status().isBadRequest());
    http.perform(get("/pedidos/6f1c1f0e-1111-4c4c-9c9c-000000000000")).andExpect(status().isNotFound());
  }

  @Test
  void la_lista_se_pagina_con_cursor_sin_repetir_ni_perder_pedidos() throws Exception {
    var creados = new java.util.ArrayList<String>();
    for (int i = 0; i < 5; i++) creados.add(idDe(crear("pagina-000" + i, CUERPO)));

    var vistos = new java.util.ArrayList<String>();
    String cursor = null;
    int paginas = 0;
    do {
      var req = get("/pedidos").param("tiendaId", "t-07").param("limite", "2");
      if (cursor != null) req.param("cursor", cursor);
      var cuerpo = json.readTree(http.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
      cuerpo.get("elementos").forEach(e -> vistos.add(e.get("id").asText()));
      cursor = cuerpo.hasNonNull("siguiente") ? cuerpo.get("siguiente").asText() : null;
      paginas++;
    } while (cursor != null);

    assertThat(paginas).isEqualTo(3);
    assertThat(vistos).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(creados);
    http.perform(get("/pedidos").param("cursor", "no-es-un-cursor")).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.codigo").value("DATO_INVALIDO"));
  }

  @Test
  void listar_por_tienda_y_salud() throws Exception {
    crear("prueba-0001", CUERPO);
    crear("prueba-0002", CUERPO.replace("t-07", "t-99"));
    http.perform(get("/pedidos").param("tiendaId", "t-07")).andExpect(status().isOk())
        .andExpect(jsonPath("$.elementos.length()").value(1));
    http.perform(get("/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
  }

  @Test
  void el_navegador_puede_llamar_desde_otro_origen_con_la_api_key() throws Exception {
    var origen = "https://ops.ejemplo.com";
    http.perform(options("/pedidos").header("Origin", origen)
            .header("Access-Control-Request-Method", "GET")
            .header("Access-Control-Request-Headers", "x-api-key"))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", origen));
    http.perform(get("/pedidos").param("tiendaId", "t-07").header("Origin", origen))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", origen));
  }
}
