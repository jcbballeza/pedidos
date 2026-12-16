package com.pedidos.aplicacion.error;

public final class ClaveDeIdempotenciaReutilizada extends RuntimeException {
  public ClaveDeIdempotenciaReutilizada() {
    super("La Idempotency-Key ya se usó con un pedido distinto");
  }
}
