package com.pedidos.pos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pedidos.pos.aplicacion.RegistroDeEventos;
import com.pedidos.pos.aplicacion.SincronizarEstadoConPos;
import com.pedidos.pos.aplicacion.SincronizarEstadoConPos.Resultado;
import com.pedidos.pos.aplicacion.SistemaPos;
import com.pedidos.pos.dominio.CambioDeEstadoRecibido;
import com.pedidos.pos.dominio.MensajeInvalido;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SincronizarEstadoConPosTest {
  static final String PEDIDO = UUID.randomUUID().toString();

  static class RegistroEnMemoria implements RegistroDeEventos {
    final Set<String> procesados = new HashSet<>();
    final Map<String, Long> versiones = new HashMap<>();

    public boolean yaProcesado(String id) { return procesados.contains(id); }

    public OptionalLong versionAplicada(String p) {
      return versiones.containsKey(p) ? OptionalLong.of(versiones.get(p)) : OptionalLong.empty();
    }

    public boolean confirmar(CambioDeEstadoRecibido c) {
      if (!procesados.add(c.eventoId())) return false;
      versiones.merge(c.pedidoId(), c.version(), Math::max);
      return true;
    }
  }

  static class PosDePrueba implements SistemaPos {
    final List<CambioDeEstadoRecibido> recibidos = new ArrayList<>();
    boolean caido;

    public void actualizarEstado(CambioDeEstadoRecibido c) throws PosNoDisponible {
      if (caido) throw new PosNoDisponible("caído", null);
      recibidos.add(c);
    }
  }

  final RegistroEnMemoria registro = new RegistroEnMemoria();
  final PosDePrueba pos = new PosDePrueba();
  final SincronizarEstadoConPos casoDeUso = new SincronizarEstadoConPos(registro, pos);

  static CambioDeEstadoRecibido cambio(long version, String nuevo) {
    return new CambioDeEstadoRecibido(UUID.randomUUID().toString(), PEDIDO, version, "t1", "CREADO", nuevo, Instant.now());
  }

  @Test
  void aplica_un_cambio_nuevo_y_lo_registra() throws Exception {
    var c = cambio(2, "CONFIRMADO");
    assertThat(casoDeUso.procesar(c)).isEqualTo(Resultado.APLICADO);
    assertThat(pos.recibidos).containsExactly(c);
    assertThat(registro.versionAplicada(PEDIDO)).hasValue(2);
  }

  @Test
  void la_misma_entrega_dos_veces_llega_una_sola_vez_al_pos() throws Exception {
    var c = cambio(2, "CONFIRMADO");
    casoDeUso.procesar(c);
    assertThat(casoDeUso.procesar(c)).isEqualTo(Resultado.DUPLICADO);
    assertThat(pos.recibidos).hasSize(1);
  }

  @Test
  void un_evento_mas_viejo_que_lo_aplicado_se_descarta() throws Exception {
    casoDeUso.procesar(cambio(3, "EN_PREPARACION"));
    assertThat(casoDeUso.procesar(cambio(2, "CONFIRMADO"))).isEqualTo(Resultado.OBSOLETO);
    assertThat(pos.recibidos).extracting(CambioDeEstadoRecibido::estadoNuevo).containsExactly("EN_PREPARACION");
  }

  @Test
  void si_el_pos_falla_no_se_registra_nada_y_el_reintento_si_aplica() throws Exception {
    var c = cambio(2, "CONFIRMADO");
    pos.caido = true;
    assertThatThrownBy(() -> casoDeUso.procesar(c)).isInstanceOf(SistemaPos.PosNoDisponible.class);
    assertThat(registro.procesados).isEmpty();
    pos.caido = false;
    assertThat(casoDeUso.procesar(c)).isEqualTo(Resultado.APLICADO);
  }

  @Test
  void el_modelo_rechaza_datos_fuera_de_contrato() {
    assertThatThrownBy(() -> new CambioDeEstadoRecibido("x", PEDIDO, 2, "t1", "CREADO", "LISTO", Instant.now()))
        .isInstanceOf(MensajeInvalido.class).hasMessageContaining("eventoId");
    assertThatThrownBy(() -> new CambioDeEstadoRecibido(UUID.randomUUID().toString(), PEDIDO, 1, "t1", "CREADO", "LISTO", Instant.now()))
        .isInstanceOf(MensajeInvalido.class).hasMessageContaining("version");
  }
}
