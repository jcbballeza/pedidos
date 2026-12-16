package com.pedidos.dominio.comun;

public final class TransicionInvalida extends ExcepcionDeDominio {
  public TransicionInvalida(String mensaje) {
    super("TRANSICION_INVALIDA", mensaje);
  }
}
