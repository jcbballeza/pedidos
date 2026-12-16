package com.pedidos.pos.aplicacion;

import com.pedidos.pos.aplicacion.SistemaPos.PosNoDisponible;
import com.pedidos.pos.dominio.CambioDeEstadoRecibido;

public class SincronizarEstadoConPos {
  public enum Resultado { APLICADO, DUPLICADO, OBSOLETO }

  private final RegistroDeEventos registro;
  private final SistemaPos pos;

  public SincronizarEstadoConPos(RegistroDeEventos registro, SistemaPos pos) {
    this.registro = registro;
    this.pos = pos;
  }

  public Resultado procesar(CambioDeEstadoRecibido cambio) throws PosNoDisponible {
    if (registro.yaProcesado(cambio.eventoId())) return Resultado.DUPLICADO;
    var aplicada = registro.versionAplicada(cambio.pedidoId());
    if (aplicada.isPresent() && aplicada.getAsLong() >= cambio.version()) return Resultado.OBSOLETO;
    // Si el POS falla no se registra nada y Pub/Sub reintenta.
    pos.actualizarEstado(cambio);
    return registro.confirmar(cambio) ? Resultado.APLICADO : Resultado.DUPLICADO;
  }
}
