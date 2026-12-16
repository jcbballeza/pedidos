package com.pedidos.dominio.pedido;

import com.pedidos.dominio.comun.Validar;
import java.util.regex.Pattern;

public record Sku(String valor) {
  private static final Pattern FORMATO = Pattern.compile("[A-Za-z0-9-]{1,30}");

  public Sku {
    Validar.patron(valor, FORMATO, "sku");
  }
}
