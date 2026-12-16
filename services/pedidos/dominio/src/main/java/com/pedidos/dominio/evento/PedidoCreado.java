package com.pedidos.dominio.evento;

import com.pedidos.dominio.pedido.ClienteId;
import com.pedidos.dominio.pedido.Dinero;
import com.pedidos.dominio.pedido.LineaPedido;
import com.pedidos.dominio.pedido.PedidoId;
import com.pedidos.dominio.pedido.TiendaId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PedidoCreado(
    UUID eventoId,
    PedidoId pedidoId,
    long version,
    Instant ocurridoEn,
    ClienteId clienteId,
    TiendaId tiendaId,
    List<LineaPedido> lineas,
    Dinero total)
    implements EventoDeDominio {
  public PedidoCreado {
    lineas = List.copyOf(lineas);
  }
}
