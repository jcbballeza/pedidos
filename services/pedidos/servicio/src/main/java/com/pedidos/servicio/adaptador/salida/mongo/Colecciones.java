package com.pedidos.servicio.adaptador.salida.mongo;

public final class Colecciones {
  public static final String PEDIDOS = "pedidos";
  public static final String OUTBOX = "pedidos_outbox";
  public static final String IDEMPOTENCIA = "pedidos_idempotencia";
  public static final String RELAY = "pedidos_relay";

  private Colecciones() {}
}
