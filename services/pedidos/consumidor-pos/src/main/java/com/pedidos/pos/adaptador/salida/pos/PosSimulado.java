package com.pedidos.pos.adaptador.salida.pos;

import com.pedidos.pos.aplicacion.SistemaPos;
import com.pedidos.pos.dominio.CambioDeEstadoRecibido;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
// POS de prueba. Las tiendas en POS_TIENDAS_CAIDAS fallan para probar reintentos y DLQ.
public class PosSimulado implements SistemaPos {
  private static final Logger log = LoggerFactory.getLogger(PosSimulado.class);
  private final Set<String> tiendasCaidas;

  public PosSimulado(@Value("${pos.tiendas-caidas:}") Set<String> tiendasCaidas) {
    this.tiendasCaidas = tiendasCaidas;
  }

  @Override
  public void actualizarEstado(CambioDeEstadoRecibido cambio) throws PosNoDisponible {
    if (tiendasCaidas.contains(cambio.tiendaId())) {
      throw new PosNoDisponible("POS de la tienda " + cambio.tiendaId() + " sin respuesta", null);
    }
    log.atInfo().addKeyValue("idempotencyKey", cambio.eventoId()).addKeyValue("tiendaId", cambio.tiendaId())
        .addKeyValue("pedidoId", cambio.pedidoId()).addKeyValue("estado", cambio.estadoNuevo())
        .log("estado enviado al POS");
  }
}
