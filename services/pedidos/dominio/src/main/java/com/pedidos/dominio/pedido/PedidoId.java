package com.pedidos.dominio.pedido;

import com.pedidos.dominio.comun.DatoInvalido;
import com.pedidos.dominio.comun.Validar;
import java.util.UUID;

public record PedidoId(UUID valor) {
  public PedidoId {
    Validar.presente(valor, "pedidoId");
  }

  public static PedidoId nuevo() {
    return new PedidoId(UUID.randomUUID());
  }

  public static PedidoId de(String texto) {
    try {
      return new PedidoId(UUID.fromString(Validar.presente(texto, "pedidoId")));
    } catch (IllegalArgumentException e) {
      throw new DatoInvalido("pedidoId debe ser un UUID");
    }
  }

  @Override
  public String toString() {
    return valor.toString();
  }
}
