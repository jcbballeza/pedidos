package com.pedidos.aplicacion.servicio;

import com.pedidos.dominio.pedido.ClienteId;
import com.pedidos.dominio.pedido.LineaPedido;
import com.pedidos.dominio.pedido.TiendaId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

final class Huella {
  private Huella() {}

  static String de(ClienteId cliente, TiendaId tienda, List<LineaPedido> lineas) {
    var texto = new StringBuilder(cliente.valor()).append('|').append(tienda.valor());
    for (var l : lineas) {
      texto.append('|').append(l.sku().valor()).append(':').append(l.cantidad().valor())
          .append(':').append(l.precioUnitario().monto().toPlainString())
          .append(':').append(l.precioUnitario().moneda().getCurrencyCode());
    }
    try {
      var digest = MessageDigest.getInstance("SHA-256").digest(texto.toString().getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
