package com.pedidos.servicio;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pedidos.dominio.evento.EventoDeDominio;
import com.pedidos.dominio.pedido.Cantidad;
import com.pedidos.dominio.pedido.ClienteId;
import com.pedidos.dominio.pedido.Dinero;
import com.pedidos.dominio.pedido.EstadoPedido;
import com.pedidos.dominio.pedido.LineaPedido;
import com.pedidos.dominio.pedido.Pedido;
import com.pedidos.dominio.pedido.Sku;
import com.pedidos.dominio.pedido.TiendaId;
import com.pedidos.servicio.adaptador.mensajeria.SerializadorDeEventos;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class ContratoDeEventosTest {
  final ObjectMapper json = new ObjectMapper();
  final SerializadorDeEventos serializador = new SerializadorDeEventos(json);

  @Test
  void PedidoCreado_y_EstadoCambiado_respetan_el_contrato_publicado() throws Exception {
    var pedido = Pedido.crear(new ClienteId("cliente-42"), new TiendaId("tienda-001"),
        List.of(new LineaPedido(new Sku("CAFE-AMERICANO"), new Cantidad(2), Dinero.de("45.00", "MXN"))), Instant.now());
    pedido.cambiarEstado(EstadoPedido.CONFIRMADO, Instant.now());
    List<EventoDeDominio> eventos = pedido.extraerEventos();

    for (var evento : eventos) {
      var producido = json.readTree(serializador.aJson(evento));
      var ejemplo = json.readTree(Files.readString(Path.of("../../../contracts/ejemplos/" + evento.tipo() + ".json")));
      assertThat(rutas(producido, "")).as(evento.tipo()).isEqualTo(rutas(ejemplo, ""));
      assertThat(producido.get("versionEsquema").asInt()).isEqualTo(1);
    }
  }

  static TreeSet<String> rutas(JsonNode nodo, String prefijo) {
    var r = new TreeSet<String>();
    if (nodo.isObject()) {
      nodo.properties().forEach(e -> r.addAll(rutas(e.getValue(), prefijo + e.getKey() + ".")));
    } else if (nodo.isArray()) {
      nodo.forEach(n -> r.addAll(rutas(n, prefijo + "[].")));
    } else {
      r.add(prefijo.substring(0, prefijo.length() - 1) + ":" + nodo.getNodeType());
    }
    return r;
  }
}
