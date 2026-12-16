package com.pedidos.pos.aplicacion;

import com.pedidos.pos.dominio.CambioDeEstadoRecibido;
import java.util.OptionalLong;

public interface RegistroDeEventos {
  boolean yaProcesado(String eventoId);

  OptionalLong versionAplicada(String pedidoId);

  boolean confirmar(CambioDeEstadoRecibido cambio);
}
