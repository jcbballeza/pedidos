package com.pedidos.dominio.pedido;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pedidos.dominio.comun.DatoInvalido;
import com.pedidos.dominio.comun.TransicionInvalida;
import com.pedidos.dominio.comun.Validar;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class LimitesDelDominioTest {
  static final Instant T0 = Instant.parse("2026-12-05T10:00:00Z");

  static LineaPedido linea() {
    return new LineaPedido(new Sku("A1"), new Cantidad(1), Dinero.de("10.00", "MXN"));
  }

  @ParameterizedTest
  @ValueSource(ints = {1, Cantidad.MAXIMA})
  void la_cantidad_acepta_sus_extremos(int valor) {
    assertThat(new Cantidad(valor).valor()).isEqualTo(valor);
  }

  @ParameterizedTest
  @ValueSource(ints = {0, Cantidad.MAXIMA + 1})
  void la_cantidad_rechaza_lo_que_esta_fuera(int valor) {
    assertThatThrownBy(() -> new Cantidad(valor)).isInstanceOf(DatoInvalido.class);
  }

  @Test
  void el_pedido_acepta_exactamente_el_maximo_de_lineas_y_rechaza_una_mas() {
    var tope = Collections.nCopies(Pedido.MAXIMO_DE_LINEAS, linea());
    assertThat(Pedido.crear(new ClienteId("c-1"), new TiendaId("t-1"), tope, T0).lineas()).hasSize(Pedido.MAXIMO_DE_LINEAS);

    var excedido = Collections.nCopies(Pedido.MAXIMO_DE_LINEAS + 1, linea());
    assertThatThrownBy(() -> Pedido.crear(new ClienteId("c-1"), new TiendaId("t-1"), excedido, T0))
        .isInstanceOf(DatoInvalido.class).hasMessageContaining("máximo");
  }

  @Test
  void el_pedido_expone_lo_que_recibio() {
    var lineas = List.of(linea());
    var p = Pedido.crear(new ClienteId("c-9"), new TiendaId("t-9"), lineas, T0);
    assertThat(p.clienteId()).isEqualTo(new ClienteId("c-9"));
    assertThat(p.tiendaId()).isEqualTo(new TiendaId("t-9"));
    assertThat(p.lineas()).isEqualTo(lineas);
    assertThat(p.creadoEn()).isEqualTo(T0);
  }

  @ParameterizedTest
  @EnumSource(value = EstadoPedido.class, names = {"ENTREGADO", "CANCELADO"}, mode = EnumSource.Mode.EXCLUDE)
  void solo_entregado_y_cancelado_son_finales(EstadoPedido estado) {
    assertThat(estado.esFinal()).isFalse();
    assertThat(EnumSet.of(EstadoPedido.ENTREGADO, EstadoPedido.CANCELADO)).allMatch(EstadoPedido::esFinal);
  }

  @Test
  void el_id_del_pedido_ida_y_vuelta_como_texto() {
    var id = PedidoId.nuevo();
    assertThat(PedidoId.de(id.toString())).isEqualTo(id);
    assertThat(id.toString()).isEqualTo(id.valor().toString());
    assertThatThrownBy(() -> PedidoId.de("no-es-uuid")).isInstanceOf(DatoInvalido.class);
  }

  @Test
  void validar_patron_devuelve_el_valor_aceptado() {
    assertThat(Validar.patron("abc", Pattern.compile("[a-z]+"), "campo")).isEqualTo("abc");
    assertThatThrownBy(() -> Validar.patron("ABC", Pattern.compile("[a-z]+"), "campo")).isInstanceOf(DatoInvalido.class);
  }

  @Test
  void las_excepciones_de_dominio_traen_su_codigo_estable() {
    assertThat(new TransicionInvalida("x").codigo()).isEqualTo("TRANSICION_INVALIDA");
    assertThat(new DatoInvalido("x").codigo()).isEqualTo("DATO_INVALIDO");
  }
}
