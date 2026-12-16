package com.pedidos.servicio.adaptador.salida.mongo;

import com.pedidos.dominio.pedido.Cantidad;
import com.pedidos.dominio.pedido.CambioDeEstado;
import com.pedidos.dominio.pedido.ClienteId;
import com.pedidos.dominio.pedido.Dinero;
import com.pedidos.dominio.pedido.EstadoPedido;
import com.pedidos.dominio.pedido.LineaPedido;
import com.pedidos.dominio.pedido.Pedido;
import com.pedidos.dominio.pedido.PedidoId;
import com.pedidos.dominio.pedido.Sku;
import com.pedidos.dominio.pedido.TiendaId;
import java.util.Currency;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.bson.types.Decimal128;

final class MapeoPedido {
  private MapeoPedido() {}

  static Document aDocumento(Pedido p) {
    var moneda = p.total().moneda().getCurrencyCode();
    return new Document("_id", p.id().toString())
        .append("clienteId", p.clienteId().valor())
        .append("tiendaId", p.tiendaId().valor())
        .append("estado", p.estado().name())
        .append("version", p.version())
        .append("moneda", moneda)
        .append("total", new Decimal128(p.total().monto()))
        .append("lineas", p.lineas().stream().map(l -> new Document("sku", l.sku().valor())
            .append("cantidad", l.cantidad().valor())
            .append("precioUnitario", new Decimal128(l.precioUnitario().monto()))).toList())
        .append("historial", p.historial().stream().map(h -> new Document("estado", h.estado().name())
            .append("version", h.version())
            .append("en", Date.from(h.en()))).toList())
        .append("creadoEn", Date.from(p.creadoEn()))
        .append("actualizadoEn", Date.from(p.actualizadoEn()));
  }

  static Pedido aPedido(Document d) {
    var moneda = Currency.getInstance(d.getString("moneda"));
    List<LineaPedido> lineas = d.getList("lineas", Document.class).stream()
        .map(l -> new LineaPedido(new Sku(l.getString("sku")), new Cantidad(l.getInteger("cantidad")),
            new Dinero(l.get("precioUnitario", Decimal128.class).bigDecimalValue(), moneda)))
        .toList();
    List<CambioDeEstado> historial = d.getList("historial", Document.class).stream()
        .map(h -> new CambioDeEstado(EstadoPedido.valueOf(h.getString("estado")),
            ((Number) h.get("version")).longValue(), h.getDate("en").toInstant()))
        .toList();
    return Pedido.reconstituir(
        PedidoId.de(d.getString("_id")),
        new ClienteId(d.getString("clienteId")),
        new TiendaId(d.getString("tiendaId")),
        lineas,
        EstadoPedido.valueOf(d.getString("estado")),
        ((Number) d.get("version")).longValue(),
        d.getDate("creadoEn").toInstant(),
        d.getDate("actualizadoEn").toInstant(),
        historial);
  }
}
