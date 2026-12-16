package com.pedidos.servicio.adaptador.mensajeria;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pedidos.dominio.evento.EstadoCambiado;
import com.pedidos.dominio.evento.EventoDeDominio;
import com.pedidos.dominio.evento.PedidoCreado;
import com.pedidos.dominio.pedido.Dinero;
import com.pedidos.dominio.pedido.EstadoPedido;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class SerializadorDeEventos {
  public static final int VERSION_ESQUEMA = 1;
  private final ObjectMapper json;

  public SerializadorDeEventos(ObjectMapper json) {
    this.json = json;
  }

  public String aJson(EventoDeDominio evento) {
    var mensaje = new LinkedHashMap<String, Object>();
    mensaje.put("eventoId", evento.eventoId().toString());
    mensaje.put("tipo", evento.tipo());
    mensaje.put("versionEsquema", VERSION_ESQUEMA);
    mensaje.put("pedidoId", evento.pedidoId().toString());
    mensaje.put("version", evento.version());
    mensaje.put("ocurridoEn", evento.ocurridoEn().toString());
    mensaje.put("datos", datos(evento));
    try {
      return json.writeValueAsString(mensaje);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("No se pudo serializar " + evento.tipo(), e);
    }
  }

  private static Map<String, Object> datos(EventoDeDominio evento) {
    var d = new LinkedHashMap<String, Object>();
    switch (evento) {
      case PedidoCreado e -> {
        d.put("clienteId", e.clienteId().valor());
        d.put("tiendaId", e.tiendaId().valor());
        d.put("estado", EstadoPedido.CREADO.name());
        d.put("lineas", e.lineas().stream().map(l -> Map.of(
            "sku", l.sku().valor(),
            "cantidad", l.cantidad().valor(),
            "precioUnitario", dinero(l.precioUnitario()))).toList());
        d.put("total", dinero(e.total()));
      }
      case EstadoCambiado e -> {
        d.put("tiendaId", e.tiendaId().valor());
        d.put("estadoAnterior", e.estadoAnterior().name());
        d.put("estadoNuevo", e.estadoNuevo().name());
      }
    }
    return d;
  }

  static Map<String, String> dinero(Dinero dinero) {
    return Map.of("monto", dinero.monto().toPlainString(), "moneda", dinero.moneda().getCurrencyCode());
  }
}
