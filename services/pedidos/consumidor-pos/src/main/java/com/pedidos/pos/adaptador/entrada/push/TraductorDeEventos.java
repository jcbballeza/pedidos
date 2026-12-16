package com.pedidos.pos.adaptador.entrada.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pedidos.pos.dominio.CambioDeEstadoRecibido;
import com.pedidos.pos.dominio.MensajeInvalido;
import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import org.springframework.stereotype.Component;

@Component
public class TraductorDeEventos {
  public static final String TIPO_ESTADO_CAMBIADO = "EstadoCambiado";
  static final int VERSION_ESQUEMA_SOPORTADA = 1;

  private final ObjectMapper json;

  public TraductorDeEventos(ObjectMapper json) {
    this.json = json;
  }

  public JsonNode leer(byte[] datos) {
    try {
      var nodo = json.readTree(datos);
      if (nodo == null || !nodo.isObject()) throw new MensajeInvalido("el mensaje no es un objeto JSON");
      return nodo;
    } catch (IOException e) {
      throw new MensajeInvalido("el mensaje no es JSON válido", e);
    }
  }

  public String tipo(JsonNode evento) {
    return texto(evento, "tipo");
  }

  public CambioDeEstadoRecibido aCambioDeEstado(JsonNode evento) {
    var versionEsquema = evento.path("versionEsquema").asInt(-1);
    if (versionEsquema != VERSION_ESQUEMA_SOPORTADA) {
      throw new MensajeInvalido("versionEsquema " + versionEsquema + " no soportada");
    }
    var datos = evento.path("datos");
    if (!evento.path("version").canConvertToLong()) throw new MensajeInvalido("version debe ser entero");
    try {
      return new CambioDeEstadoRecibido(
          texto(evento, "eventoId"),
          texto(evento, "pedidoId"),
          evento.path("version").asLong(),
          texto(datos, "tiendaId"),
          texto(datos, "estadoAnterior"),
          texto(datos, "estadoNuevo"),
          Instant.parse(texto(evento, "ocurridoEn")));
    } catch (DateTimeParseException e) {
      throw new MensajeInvalido("ocurridoEn no es una fecha ISO-8601", e);
    }
  }

  private static String texto(JsonNode nodo, String campo) {
    var valor = nodo.path(campo);
    if (!valor.isTextual()) throw new MensajeInvalido("falta el campo de texto '" + campo + "'");
    return valor.asText();
  }
}
