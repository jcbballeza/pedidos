package com.pedidos.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pedidos.aplicacion.error.ClaveDeIdempotenciaInvalida;
import com.pedidos.aplicacion.error.ClaveDeIdempotenciaReutilizada;
import com.pedidos.aplicacion.error.ConflictoDeVersion;
import com.pedidos.aplicacion.error.PedidoNoEncontrado;
import com.pedidos.aplicacion.puerto.entrada.CambiarEstadoPedido;
import com.pedidos.aplicacion.puerto.entrada.CrearPedido;
import com.pedidos.aplicacion.puerto.salida.RepositorioDePedidos.RegistroDeIdempotencia;
import com.pedidos.aplicacion.servicio.ServicioDePedidos;
import com.pedidos.dominio.comun.TransicionInvalida;
import com.pedidos.dominio.evento.EstadoCambiado;
import com.pedidos.dominio.evento.PedidoCreado;
import com.pedidos.dominio.pedido.EstadoPedido;
import com.pedidos.dominio.pedido.PedidoId;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ServicioDePedidosTest {
  RepositorioEnMemoria repo;
  ServicioDePedidos servicio;

  @BeforeEach
  void preparar() {
    repo = new RepositorioEnMemoria();
    servicio = new ServicioDePedidos(repo, Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC));
  }

  static CrearPedido.Comando comando(String clave, int cantidad) {
    return new CrearPedido.Comando(clave, "c-100", "t-07", "MXN",
        List.of(new CrearPedido.Linea("A1", cantidad, "349.50")));
  }

  @Test
  void crear_guarda_el_pedido_y_su_evento_juntos() {
    var r = servicio.crear(comando("clave-0001", 2));
    assertThat(r.repetido()).isFalse();
    assertThat(repo.pedidos).containsKey(r.pedido().id());
    assertThat(repo.outbox).singleElement().isInstanceOf(PedidoCreado.class);
  }

  @Test
  void la_misma_llave_y_el_mismo_pedido_devuelven_el_original_sin_otro_evento() {
    var a = servicio.crear(comando("clave-0001", 2));
    var b = servicio.crear(comando("clave-0001", 2));
    assertThat(b.repetido()).isTrue();
    assertThat(b.pedido().id()).isEqualTo(a.pedido().id());
    assertThat(repo.pedidos).hasSize(1);
    assertThat(repo.outbox).hasSize(1);
  }

  @Test
  void la_misma_llave_con_otro_pedido_es_un_error() {
    servicio.crear(comando("clave-0001", 2));
    assertThatThrownBy(() -> servicio.crear(comando("clave-0001", 3)))
        .isInstanceOf(ClaveDeIdempotenciaReutilizada.class);
  }

  @Test
  void dos_peticiones_simultaneas_con_la_misma_llave_crean_un_solo_pedido() {
    var original = servicio.crear(comando("clave-0002", 1)).pedido();
    repo.claves.clear();
    repo.carreraPendiente = new RegistroDeIdempotencia("clave-0001", huellaDe("clave-0001"), original.id());
    var r = servicio.crear(comando("clave-0001", 1));
    assertThat(r.repetido()).isTrue();
    assertThat(r.pedido().id()).isEqualTo(original.id());
  }

  private String huellaDe(String clave) {
    var otro = new RepositorioEnMemoria();
    new ServicioDePedidos(otro, Clock.systemUTC()).crear(comando(clave, 1));
    return otro.claves.get(clave).huella();
  }

  @Test
  void sin_llave_o_con_llave_corta_se_rechaza() {
    assertThatThrownBy(() -> servicio.crear(comando(null, 1))).isInstanceOf(ClaveDeIdempotenciaInvalida.class);
    assertThatThrownBy(() -> servicio.crear(comando("corta", 1))).isInstanceOf(ClaveDeIdempotenciaInvalida.class);
  }

  @Test
  void cambiar_estado_con_la_version_correcta_genera_EstadoCambiado() {
    var p = servicio.crear(comando("clave-0001", 2)).pedido();
    var cambiado = servicio.cambiar(new CambiarEstadoPedido.Comando(p.id(), EstadoPedido.CONFIRMADO, 1));
    assertThat(cambiado.version()).isEqualTo(2);
    assertThat(repo.outbox).last().isInstanceOf(EstadoCambiado.class);
  }

  @Test
  void una_version_vieja_da_conflicto_y_no_genera_evento() {
    var p = servicio.crear(comando("clave-0001", 2)).pedido();
    servicio.cambiar(new CambiarEstadoPedido.Comando(p.id(), EstadoPedido.CONFIRMADO, 1));
    assertThatThrownBy(() -> servicio.cambiar(new CambiarEstadoPedido.Comando(p.id(), EstadoPedido.CANCELADO, 1)))
        .isInstanceOf(ConflictoDeVersion.class);
    assertThat(repo.outbox).hasSize(2);
  }

  @Test
  void un_salto_invalido_no_guarda_nada() {
    var p = servicio.crear(comando("clave-0001", 2)).pedido();
    assertThatThrownBy(() -> servicio.cambiar(new CambiarEstadoPedido.Comando(p.id(), EstadoPedido.ENTREGADO, 1)))
        .isInstanceOf(TransicionInvalida.class);
    assertThat(repo.outbox).hasSize(1);
  }

  @Test
  void un_pedido_inexistente_da_no_encontrado() {
    assertThatThrownBy(() -> servicio.obtener(PedidoId.nuevo())).isInstanceOf(PedidoNoEncontrado.class);
  }
}
