package com.pedidos.dominio.pedido;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pedidos.dominio.comun.DatoInvalido;
import com.pedidos.dominio.comun.TransicionInvalida;
import com.pedidos.dominio.evento.EstadoCambiado;
import com.pedidos.dominio.evento.PedidoCreado;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PedidoTest {
  static final Instant T0 = Instant.parse("2026-12-05T10:00:00Z");
  static final Instant T1 = Instant.parse("2026-12-05T10:05:00Z");

  static LineaPedido linea(String sku, int cantidad, String precio) {
    return new LineaPedido(new Sku(sku), new Cantidad(cantidad), Dinero.de(precio, "MXN"));
  }

  static Pedido nuevo() {
    return Pedido.crear(new ClienteId("c-100"), new TiendaId("t-07"),
        List.of(linea("A1", 2, "349.50"), linea("B2", 1, "100.00")), T0);
  }

  @Nested
  @DisplayName("Al crear")
  class Crear {
    @Test
    void queda_en_CREADO_version_1_con_total_calculado() {
      var p = nuevo();
      assertThat(p.estado()).isEqualTo(EstadoPedido.CREADO);
      assertThat(p.version()).isEqualTo(1);
      assertThat(p.total()).isEqualTo(Dinero.de("799.00", "MXN"));
      assertThat(p.historial()).containsExactly(new CambioDeEstado(EstadoPedido.CREADO, 1, T0));
    }

    @Test
    void registra_un_solo_PedidoCreado_con_la_version_1() {
      var p = nuevo();
      var eventos = p.extraerEventos();
      assertThat(eventos).singleElement().isInstanceOfSatisfying(PedidoCreado.class, e -> {
        assertThat(e.pedidoId()).isEqualTo(p.id());
        assertThat(e.version()).isEqualTo(1);
        assertThat(e.total()).isEqualTo(p.total());
        assertThat(e.tipo()).isEqualTo("PedidoCreado");
      });
      assertThat(p.extraerEventos()).as("los eventos se entregan una sola vez").isEmpty();
    }

    @Test
    void rechaza_pedidos_sin_lineas() {
      assertThatThrownBy(() -> Pedido.crear(new ClienteId("c1"), new TiendaId("t1"), List.of(), T0))
          .isInstanceOf(DatoInvalido.class).hasMessageContaining("al menos una línea");
    }

    @Test
    void rechaza_mas_de_100_lineas() {
      var lineas = Collections.nCopies(101, linea("A1", 1, "1.00"));
      assertThatThrownBy(() -> Pedido.crear(new ClienteId("c1"), new TiendaId("t1"), lineas, T0))
          .isInstanceOf(DatoInvalido.class);
    }

    @Test
    void rechaza_mezclar_monedas() {
      var lineas = List.of(linea("A1", 1, "1.00"),
          new LineaPedido(new Sku("B1"), new Cantidad(1), Dinero.de("1.00", "USD")));
      assertThatThrownBy(() -> Pedido.crear(new ClienteId("c1"), new TiendaId("t1"), lineas, T0))
          .isInstanceOf(DatoInvalido.class).hasMessageContaining("monedas");
    }
  }

  @Nested
  @DisplayName("Al cambiar de estado")
  class CambiarEstado {
    @Test
    void un_cambio_valido_sube_la_version_y_registra_EstadoCambiado() {
      var p = nuevo();
      p.extraerEventos();
      p.cambiarEstado(EstadoPedido.CONFIRMADO, T1);

      assertThat(p.version()).isEqualTo(2);
      assertThat(p.actualizadoEn()).isEqualTo(T1);
      assertThat(p.extraerEventos()).singleElement().isInstanceOfSatisfying(EstadoCambiado.class, e -> {
        assertThat(e.estadoAnterior()).isEqualTo(EstadoPedido.CREADO);
        assertThat(e.estadoNuevo()).isEqualTo(EstadoPedido.CONFIRMADO);
        assertThat(e.version()).isEqualTo(2);
        assertThat(e.tiendaId()).isEqualTo(new TiendaId("t-07"));
      });
    }

    @ParameterizedTest(name = "{0} -> {1} no se permite")
    @CsvSource({"CREADO,ENTREGADO", "CREADO,LISTO", "LISTO,CANCELADO", "ENTREGADO,CANCELADO", "CANCELADO,CONFIRMADO"})
    void un_salto_invalido_falla_sin_cambiar_nada(EstadoPedido desde, EstadoPedido hacia) {
      var p = Pedido.reconstituir(PedidoId.nuevo(), new ClienteId("c1"), new TiendaId("t1"),
          List.of(linea("A1", 1, "1.00")), desde, 3, T0, T0, List.of());
      assertThatThrownBy(() -> p.cambiarEstado(hacia, T1)).isInstanceOf(TransicionInvalida.class);
      assertThat(p.estado()).isEqualTo(desde);
      assertThat(p.version()).isEqualTo(3);
      assertThat(p.extraerEventos()).isEmpty();
    }

    @Test
    void el_camino_completo_deja_5_entradas_en_el_historial() {
      var p = nuevo();
      for (var e : List.of(EstadoPedido.CONFIRMADO, EstadoPedido.EN_PREPARACION, EstadoPedido.LISTO, EstadoPedido.ENTREGADO))
        p.cambiarEstado(e, T1);
      assertThat(p.version()).isEqualTo(5);
      assertThat(p.historial()).hasSize(5);
      assertThat(p.estado().esFinal()).isTrue();
    }
  }

  @Nested
  @DisplayName("Objetos de valor")
  class ObjetosDeValor {
    @Test
    void dinero_no_acepta_negativos_ni_mas_de_2_decimales() {
      assertThatThrownBy(() -> Dinero.de("-1", "MXN")).isInstanceOf(DatoInvalido.class);
      assertThatThrownBy(() -> Dinero.de("1.001", "MXN")).isInstanceOf(DatoInvalido.class);
      assertThatThrownBy(() -> Dinero.de("1", "XXXX")).isInstanceOf(DatoInvalido.class);
    }

    @Test
    void dinero_es_igual_por_valor() {
      assertThat(Dinero.de("10", "MXN")).isEqualTo(Dinero.de("10.00", "MXN"));
    }

    @ParameterizedTest
    @CsvSource({"0", "1000", "-5"})
    void cantidad_fuera_de_rango(int valor) {
      assertThatThrownBy(() -> new Cantidad(valor)).isInstanceOf(DatoInvalido.class);
    }

    @Test
    void identificadores_validan_formato() {
      assertThatThrownBy(() -> new Sku("A1; DROP")).isInstanceOf(DatoInvalido.class);
      assertThatThrownBy(() -> new ClienteId("")).isInstanceOf(DatoInvalido.class);
      assertThatThrownBy(() -> PedidoId.de("no-es-uuid")).isInstanceOf(DatoInvalido.class);
    }
  }
}
