package com.pedidos.pos.dominio;

import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

public record CambioDeEstadoRecibido(
    String eventoId, String pedidoId, long version, String tiendaId,
    String estadoAnterior, String estadoNuevo, Instant ocurridoEn) {
  private static final Pattern UUID = Pattern.compile("[0-9a-fA-F-]{36}");
  private static final Pattern TIENDA = Pattern.compile("[A-Za-z0-9_-]{1,20}");
  private static final Pattern ESTADO = Pattern.compile("[A-Z_]{1,30}");

  public CambioDeEstadoRecibido {
    exigir(eventoId != null && UUID.matcher(eventoId).matches(), "eventoId debe ser un UUID");
    exigir(pedidoId != null && UUID.matcher(pedidoId).matches(), "pedidoId debe ser un UUID");
    exigir(version >= 2, "un cambio de estado tiene version >= 2");
    exigir(tiendaId != null && TIENDA.matcher(tiendaId).matches(), "tiendaId inválido");
    exigir(estadoAnterior != null && ESTADO.matcher(estadoAnterior).matches(), "estadoAnterior inválido");
    exigir(estadoNuevo != null && ESTADO.matcher(estadoNuevo).matches(), "estadoNuevo inválido");
    Objects.requireNonNull(ocurridoEn, "ocurridoEn");
  }

  private static void exigir(boolean condicion, String mensaje) {
    if (!condicion) throw new MensajeInvalido(mensaje);
  }
}
