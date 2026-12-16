package com.pedidos.dominio.evento;

import com.pedidos.dominio.pedido.EstadoPedido;
import com.pedidos.dominio.pedido.PedidoId;
import com.pedidos.dominio.pedido.TiendaId;
import java.time.Instant;
import java.util.UUID;

public record EstadoCambiado(
    UUID eventoId,
    PedidoId pedidoId,
    long version,
    Instant ocurridoEn,
    TiendaId tiendaId,
    EstadoPedido estadoAnterior,
    EstadoPedido estadoNuevo)
    implements EventoDeDominio {}
