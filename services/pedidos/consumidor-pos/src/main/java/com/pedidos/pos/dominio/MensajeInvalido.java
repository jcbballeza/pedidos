package com.pedidos.pos.dominio;

public class MensajeInvalido extends RuntimeException {
  public MensajeInvalido(String mensaje) {
    super(mensaje);
  }

  public MensajeInvalido(String mensaje, Throwable causa) {
    super(mensaje, causa);
  }
}
