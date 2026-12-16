package com.pedidos.aplicacion.error;

public final class ConflictoDeVersion extends RuntimeException {
  private final long versionActual;

  public ConflictoDeVersion(long versionEsperada, long versionActual) {
    super("El pedido cambió: esperabas la versión " + versionEsperada + " y va en la " + versionActual);
    this.versionActual = versionActual;
  }

  public long versionActual() {
    return versionActual;
  }
}
