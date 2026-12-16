package com.pedidos.dominio.comun;

import java.util.regex.Pattern;

public final class Validar {
  private Validar() {}

  public static <T> T presente(T valor, String campo) {
    if (valor == null) throw new DatoInvalido(campo + " es obligatorio");
    return valor;
  }

  public static String patron(String valor, Pattern patron, String campo) {
    presente(valor, campo);
    if (!patron.matcher(valor).matches())
      throw new DatoInvalido(campo + " tiene un formato inválido");
    return valor;
  }
}
