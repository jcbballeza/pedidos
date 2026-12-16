package com.pedidos.dominio.comun;

public final class DatoInvalido extends ExcepcionDeDominio {
  public DatoInvalido(String mensaje) {
    super("DATO_INVALIDO", mensaje);
  }
}
