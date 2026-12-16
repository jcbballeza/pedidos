package com.pedidos.dominio.pedido;

import com.pedidos.dominio.comun.DatoInvalido;

public record Cantidad(int valor) {
  public static final int MAXIMA = 999;

  public Cantidad {
    if (valor < 1 || valor > MAXIMA)
      throw new DatoInvalido("cantidad debe estar entre 1 y " + MAXIMA);
  }
}
