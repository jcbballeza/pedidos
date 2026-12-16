package com.pedidos.aplicacion.error;

public final class ClaveDeIdempotenciaInvalida extends RuntimeException {
  public ClaveDeIdempotenciaInvalida() {
    super("Idempotency-Key es obligatoria: de 8 a 128 caracteres [A-Za-z0-9._:-]");
  }
}
