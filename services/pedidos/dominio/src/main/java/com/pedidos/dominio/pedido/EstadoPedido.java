package com.pedidos.dominio.pedido;

import java.util.EnumSet;
import java.util.Set;

public enum EstadoPedido {
  CREADO, CONFIRMADO, EN_PREPARACION, LISTO, ENTREGADO, CANCELADO;

  public Set<EstadoPedido> siguientes() {
    return switch (this) {
      case CREADO -> EnumSet.of(CONFIRMADO, CANCELADO);
      case CONFIRMADO -> EnumSet.of(EN_PREPARACION, CANCELADO);
      case EN_PREPARACION -> EnumSet.of(LISTO, CANCELADO);
      case LISTO -> EnumSet.of(ENTREGADO);
      case ENTREGADO, CANCELADO -> EnumSet.noneOf(EstadoPedido.class);
    };
  }

  public boolean puedePasarA(EstadoPedido destino) {
    return siguientes().contains(destino);
  }

  public boolean esFinal() {
    return siguientes().isEmpty();
  }
}
