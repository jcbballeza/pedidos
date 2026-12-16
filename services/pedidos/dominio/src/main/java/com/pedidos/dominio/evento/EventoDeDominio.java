package com.pedidos.dominio.evento;

import com.pedidos.dominio.pedido.PedidoId;
import java.time.Instant;
import java.util.UUID;

public sealed interface EventoDeDominio permits PedidoCreado, EstadoCambiado {
  UUID eventoId();

  PedidoId pedidoId();

  long version();

  Instant ocurridoEn();

  default String tipo() {
    return getClass().getSimpleName();
  }
}
