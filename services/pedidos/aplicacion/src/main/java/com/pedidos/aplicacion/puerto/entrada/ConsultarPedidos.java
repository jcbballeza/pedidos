package com.pedidos.aplicacion.puerto.entrada;

import com.pedidos.dominio.pedido.EstadoPedido;
import com.pedidos.dominio.pedido.Pedido;
import com.pedidos.dominio.pedido.PedidoId;
import com.pedidos.dominio.pedido.TiendaId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ConsultarPedidos {
  Pedido obtener(PedidoId id);

  Pagina listar(Filtro filtro);

  record Cursor(Instant creadoEn, PedidoId id) {
    public static Cursor de(Pedido p) {
      return new Cursor(p.creadoEn(), p.id());
    }
  }

  record Filtro(Optional<TiendaId> tiendaId, Optional<EstadoPedido> estado, int limite, Optional<Cursor> despuesDe) {
    public static final int LIMITE_MAXIMO = 100;

    public Filtro {
      limite = Math.max(1, Math.min(limite, LIMITE_MAXIMO));
      despuesDe = despuesDe == null ? Optional.empty() : despuesDe;
    }

    public Filtro(Optional<TiendaId> tiendaId, Optional<EstadoPedido> estado, int limite) {
      this(tiendaId, estado, limite, Optional.empty());
    }
  }

  record Pagina(List<Pedido> elementos, Optional<Cursor> siguiente) {
    public Pagina {
      elementos = List.copyOf(elementos);
    }

    public static Pagina de(List<Pedido> encontrados, int limite) {
      if (encontrados.size() <= limite) return new Pagina(encontrados, Optional.empty());
      var pagina = encontrados.subList(0, limite);
      return new Pagina(pagina, Optional.of(Cursor.de(pagina.getLast())));
    }
  }
}
