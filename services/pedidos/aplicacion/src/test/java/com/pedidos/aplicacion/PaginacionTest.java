package com.pedidos.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import com.pedidos.aplicacion.puerto.entrada.ConsultarPedidos.Filtro;
import com.pedidos.aplicacion.puerto.entrada.ConsultarPedidos.Pagina;
import com.pedidos.aplicacion.puerto.entrada.CrearPedido;
import com.pedidos.aplicacion.servicio.ServicioDePedidos;
import com.pedidos.dominio.pedido.EstadoPedido;
import com.pedidos.dominio.pedido.PedidoId;
import com.pedidos.dominio.pedido.TiendaId;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PaginacionTest {
  RepositorioEnMemoria repo;
  ServicioDePedidos servicio;

  @BeforeEach
  void preparar() {
    repo = new RepositorioEnMemoria();
    servicio = new ServicioDePedidos(repo, Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC));
  }

  PedidoId crear(String clave, String tienda) {
    return servicio.crear(new CrearPedido.Comando(clave, "c-1", tienda, "MXN",
        List.of(new CrearPedido.Linea("A1", 1, "10.00")))).pedido().id();
  }

  @Test
  void el_limite_se_acota_entre_1_y_100() {
    assertThat(new Filtro(Optional.empty(), Optional.empty(), 0).limite()).isEqualTo(1);
    assertThat(new Filtro(Optional.empty(), Optional.empty(), 500).limite()).isEqualTo(Filtro.LIMITE_MAXIMO);
    assertThat(new Filtro(Optional.empty(), Optional.empty(), 20, null).despuesDe()).isEmpty();
  }

  @Test
  void recorre_todas_las_paginas_sin_repetir_aunque_compartan_fecha() {
    var creados = new ArrayList<PedidoId>();
    for (int i = 0; i < 7; i++) creados.add(crear("pagina-000" + i, "t-1"));

    var vistos = new ArrayList<PedidoId>();
    var filtro = new Filtro(Optional.empty(), Optional.empty(), 3);
    Pagina pagina;
    int paginas = 0;
    do {
      pagina = servicio.listar(filtro);
      pagina.elementos().forEach(p -> vistos.add(p.id()));
      filtro = new Filtro(Optional.empty(), Optional.empty(), 3, pagina.siguiente());
      paginas++;
    } while (pagina.siguiente().isPresent());

    assertThat(paginas).isEqualTo(3);
    assertThat(vistos).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(creados);
  }

  @Test
  void la_ultima_pagina_exacta_no_trae_cursor() {
    crear("pagina-0001", "t-1");
    crear("pagina-0002", "t-1");
    var pagina = servicio.listar(new Filtro(Optional.empty(), Optional.empty(), 2));
    assertThat(pagina.elementos()).hasSize(2);
    assertThat(pagina.siguiente()).isEmpty();
  }

  @Test
  void filtra_por_tienda_y_estado() {
    crear("pagina-0001", "t-1");
    crear("pagina-0002", "t-2");
    var pagina = servicio.listar(new Filtro(Optional.of(new TiendaId("t-2")), Optional.of(EstadoPedido.CREADO), 10));
    assertThat(pagina.elementos()).singleElement().satisfies(p -> assertThat(p.tiendaId().valor()).isEqualTo("t-2"));
    assertThat(servicio.listar(new Filtro(Optional.empty(), Optional.of(EstadoPedido.ENTREGADO), 10)).elementos()).isEmpty();
  }
}
