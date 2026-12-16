package com.pedidos.pos.aplicacion;

import com.pedidos.pos.dominio.CambioDeEstadoRecibido;

public interface SistemaPos {
  void actualizarEstado(CambioDeEstadoRecibido cambio) throws PosNoDisponible;

  class PosNoDisponible extends Exception {
    public PosNoDisponible(String mensaje, Throwable causa) {
      super(mensaje, causa);
    }
  }
}
