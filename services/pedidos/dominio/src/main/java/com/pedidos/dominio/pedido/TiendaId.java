package com.pedidos.dominio.pedido;

import com.pedidos.dominio.comun.Validar;
import java.util.regex.Pattern;

public record TiendaId(String valor) {
  private static final Pattern FORMATO = Pattern.compile("[A-Za-z0-9_-]{1,20}");

  public TiendaId {
    Validar.patron(valor, FORMATO, "tiendaId");
  }
}
