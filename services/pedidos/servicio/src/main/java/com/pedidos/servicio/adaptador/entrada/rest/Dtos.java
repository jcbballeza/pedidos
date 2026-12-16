package com.pedidos.servicio.adaptador.entrada.rest;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.pedidos.dominio.pedido.EstadoPedido;
import com.pedidos.dominio.pedido.Pedido;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

final class Dtos {
  private Dtos() {}

  record CrearPedidoRequest(
      @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{1,40}") String clienteId,
      @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{1,20}") String tiendaId,
      @Pattern(regexp = "[A-Z]{3}") String moneda,
      @NotEmpty @Size(max = 100) List<@Valid @NotNull LineaRequest> lineas) {}

  record LineaRequest(
      @NotNull @Pattern(regexp = "[A-Za-z0-9-]{1,30}") String sku,
      @NotNull @Min(1) @Max(999) Integer cantidad,
      @NotNull @DecimalMin("0.00") @Digits(integer = 9, fraction = 2) BigDecimal precioUnitario) {}

  record CambiarEstadoRequest(@NotNull EstadoPedido estado) {}

  record DineroResponse(@JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal monto, String moneda) {}

  record LineaResponse(String sku, int cantidad, DineroResponse precioUnitario, DineroResponse subtotal) {}

  record CambioResponse(EstadoPedido estado, long version, Instant en) {}

  record PedidoResponse(
      String id,
      String clienteId,
      String tiendaId,
      EstadoPedido estado,
      long version,
      List<LineaResponse> lineas,
      DineroResponse total,
      List<CambioResponse> historial,
      Instant creadoEn,
      Instant actualizadoEn) {
    static PedidoResponse de(Pedido p) {
      var moneda = p.total().moneda().getCurrencyCode();
      return new PedidoResponse(
          p.id().toString(), p.clienteId().valor(), p.tiendaId().valor(), p.estado(), p.version(),
          p.lineas().stream().map(l -> new LineaResponse(l.sku().valor(), l.cantidad().valor(),
              new DineroResponse(l.precioUnitario().monto(), moneda),
              new DineroResponse(l.subtotal().monto(), moneda))).toList(),
          new DineroResponse(p.total().monto(), moneda),
          p.historial().stream().map(h -> new CambioResponse(h.estado(), h.version(), h.en())).toList(),
          p.creadoEn(), p.actualizadoEn());
    }
  }

  record ListaPedidosResponse(List<PedidoResponse> elementos, String siguiente) {}
}
