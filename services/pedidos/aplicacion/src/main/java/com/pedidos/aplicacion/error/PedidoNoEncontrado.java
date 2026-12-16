package com.pedidos.aplicacion.error;

public final class PedidoNoEncontrado extends RuntimeException {
  public PedidoNoEncontrado(String pedidoId) {
    super("No existe el pedido " + pedidoId);
  }
}
