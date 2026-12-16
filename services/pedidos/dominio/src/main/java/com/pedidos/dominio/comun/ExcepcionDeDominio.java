package com.pedidos.dominio.comun;

public abstract sealed class ExcepcionDeDominio extends RuntimeException
    permits DatoInvalido, TransicionInvalida {
  private final String codigo;

  protected ExcepcionDeDominio(String codigo, String mensaje) {
    super(mensaje);
    this.codigo = codigo;
  }

  public String codigo() {
    return codigo;
  }
}
