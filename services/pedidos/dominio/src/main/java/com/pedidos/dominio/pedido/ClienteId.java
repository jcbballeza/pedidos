package com.pedidos.dominio.pedido;

import com.pedidos.dominio.comun.Validar;
import java.util.regex.Pattern;

public record ClienteId(String valor) {
  private static final Pattern FORMATO = Pattern.compile("[A-Za-z0-9_-]{1,40}");

  public ClienteId {
    Validar.patron(valor, FORMATO, "clienteId");
  }
}
