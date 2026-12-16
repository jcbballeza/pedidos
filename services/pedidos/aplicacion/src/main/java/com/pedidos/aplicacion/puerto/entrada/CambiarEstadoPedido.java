package com.pedidos.aplicacion.puerto.entrada;

import com.pedidos.dominio.pedido.EstadoPedido;
import com.pedidos.dominio.pedido.Pedido;
import com.pedidos.dominio.pedido.PedidoId;

public interface CambiarEstadoPedido {
  Pedido cambiar(Comando comando);

  record Comando(PedidoId pedidoId, EstadoPedido estado, long versionEsperada) {}
}
