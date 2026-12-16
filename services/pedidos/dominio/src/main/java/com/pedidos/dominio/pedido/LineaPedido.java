package com.pedidos.dominio.pedido;

import com.pedidos.dominio.comun.Validar;

public record LineaPedido(Sku sku, Cantidad cantidad, Dinero precioUnitario) {
  public LineaPedido {
    Validar.presente(sku, "sku");
    Validar.presente(cantidad, "cantidad");
    Validar.presente(precioUnitario, "precioUnitario");
  }

  public Dinero subtotal() {
    return precioUnitario.por(cantidad.valor());
  }
}
