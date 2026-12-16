package com.pedidos.servicio;

import static com.pedidos.servicio.adaptador.salida.mongo.Colecciones.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pedidos.aplicacion.error.ConflictoDeVersion;
import com.pedidos.aplicacion.puerto.salida.RepositorioDePedidos;
import com.pedidos.aplicacion.puerto.salida.RepositorioDePedidos.RegistroDeIdempotencia;
import com.pedidos.dominio.evento.EventoDeDominio;
import com.pedidos.dominio.pedido.Cantidad;
import com.pedidos.dominio.pedido.ClienteId;
import com.pedidos.dominio.pedido.Dinero;
import com.pedidos.dominio.pedido.EstadoPedido;
import com.pedidos.dominio.pedido.LineaPedido;
import com.pedidos.dominio.pedido.Pedido;
import com.pedidos.dominio.pedido.Sku;
import com.pedidos.dominio.pedido.TiendaId;
import java.time.Instant;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;

class RepositorioMongoIT extends ContenedoresIT {
  @Autowired RepositorioDePedidos repo;
  @Autowired MongoTemplate mongo;

  @BeforeEach
  void limpiar() {
    for (var c : new String[] {PEDIDOS, OUTBOX, IDEMPOTENCIA}) mongo.getCollection(c).deleteMany(new Document());
  }

  static Pedido pedido() {
    return Pedido.crear(new ClienteId("c1"), new TiendaId("t1"),
        List.of(new LineaPedido(new Sku("A1"), new Cantidad(1), Dinero.de("10.00", "MXN"))), Instant.now());
  }

  @Test
  void si_falla_el_outbox_no_se_guarda_el_pedido_ni_la_llave() {
    var p = pedido();
    var eventos = p.extraerEventos();

    mongo.insert(new Document("_id", eventos.getFirst().eventoId().toString()), OUTBOX);

    assertThatThrownBy(() -> repo.guardarNuevo(p, eventos, new RegistroDeIdempotencia("clave-0001", "h", p.id())))
        .isInstanceOf(RuntimeException.class);
    assertThat(repo.buscar(p.id())).as("ningún cambio sin su evento").isEmpty();
    assertThat(repo.buscarIdempotencia("clave-0001")).isEmpty();
  }

  @Test
  void si_falla_el_outbox_en_un_cambio_el_pedido_conserva_su_version() {
    var p = pedido();
    repo.guardarNuevo(p, p.extraerEventos(), new RegistroDeIdempotencia("clave-0001", "h", p.id()));
    p.cambiarEstado(EstadoPedido.CONFIRMADO, Instant.now());
    List<EventoDeDominio> eventos = p.extraerEventos();
    mongo.insert(new Document("_id", eventos.getFirst().eventoId().toString()), OUTBOX);

    assertThatThrownBy(() -> repo.guardarCambio(p, 1, eventos)).isInstanceOf(RuntimeException.class);
    assertThat(repo.buscar(p.id())).get().satisfies(guardado -> {
      assertThat(guardado.version()).isEqualTo(1);
      assertThat(guardado.estado()).isEqualTo(EstadoPedido.CREADO);
    });
  }

  @Test
  void una_version_vieja_da_conflicto_y_no_escribe_eventos() {
    var p = pedido();
    repo.guardarNuevo(p, p.extraerEventos(), new RegistroDeIdempotencia("clave-0001", "h", p.id()));
    p.cambiarEstado(EstadoPedido.CONFIRMADO, Instant.now());
    assertThatThrownBy(() -> repo.guardarCambio(p, 7, p.extraerEventos())).isInstanceOf(ConflictoDeVersion.class);
    assertThat(mongo.getCollection(OUTBOX).countDocuments()).isEqualTo(1);
  }

  @Test
  void una_llave_repetida_se_reporta_como_tal() {
    var a = pedido();
    repo.guardarNuevo(a, a.extraerEventos(), new RegistroDeIdempotencia("clave-0001", "h", a.id()));
    var b = pedido();
    assertThatThrownBy(() -> repo.guardarNuevo(b, b.extraerEventos(), new RegistroDeIdempotencia("clave-0001", "h", b.id())))
        .isInstanceOf(RepositorioDePedidos.ClaveYaRegistrada.class);
    assertThat(repo.buscar(b.id())).isEmpty();
  }

  @Test
  void el_mapeo_conserva_todo_el_agregado() {
    var p = pedido();
    repo.guardarNuevo(p, p.extraerEventos(), new RegistroDeIdempotencia("clave-0001", "h", p.id()));
    var leido = repo.buscar(p.id()).orElseThrow();
    assertThat(leido.total()).isEqualTo(p.total());
    assertThat(leido.lineas()).isEqualTo(p.lineas());
    assertThat(leido.historial()).hasSize(1);
    assertThat(mongo.getCollection(PEDIDOS).find().first().get("total")).isInstanceOf(org.bson.types.Decimal128.class);
  }
}
