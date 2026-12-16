package com.pedidos.dominio.pedido;

import java.time.Instant;

public record CambioDeEstado(EstadoPedido estado, long version, Instant en) {}
