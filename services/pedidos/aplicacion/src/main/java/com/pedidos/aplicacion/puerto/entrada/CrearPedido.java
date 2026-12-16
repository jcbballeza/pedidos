package com.pedidos.aplicacion.puerto.entrada;

import com.pedidos.dominio.pedido.Pedido;
import java.util.List;

public interface CrearPedido {
  Resultado crear(Comando comando);

  record Comando(
      String claveIdempotencia, String clienteId, String tiendaId, String moneda, List<Linea> lineas) {
    public Comando {
      lineas = lineas == null ? List.of() : List.copyOf(lineas);
    }
  }

  record Linea(String sku, int cantidad, String precioUnitario) {}

  record Resultado(Pedido pedido, boolean repetido) {}
}
