package com.pedidos.dominio.pedido;

import com.pedidos.dominio.comun.DatoInvalido;
import com.pedidos.dominio.comun.TransicionInvalida;
import com.pedidos.dominio.comun.Validar;
import com.pedidos.dominio.evento.EstadoCambiado;
import com.pedidos.dominio.evento.EventoDeDominio;
import com.pedidos.dominio.evento.PedidoCreado;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class Pedido {
  public static final int MAXIMO_DE_LINEAS = 100;

  private final PedidoId id;
  private final ClienteId clienteId;
  private final TiendaId tiendaId;
  private final List<LineaPedido> lineas;
  private final Dinero total;
  private final Instant creadoEn;
  private final List<CambioDeEstado> historial;
  private EstadoPedido estado;
  private long version;
  private Instant actualizadoEn;
  private final List<EventoDeDominio> eventosPendientes = new ArrayList<>();

  private Pedido(
      PedidoId id,
      ClienteId clienteId,
      TiendaId tiendaId,
      List<LineaPedido> lineas,
      EstadoPedido estado,
      long version,
      Instant creadoEn,
      Instant actualizadoEn,
      List<CambioDeEstado> historial) {
    this.id = Validar.presente(id, "pedidoId");
    this.clienteId = Validar.presente(clienteId, "clienteId");
    this.tiendaId = Validar.presente(tiendaId, "tiendaId");
    Validar.presente(lineas, "lineas");
    if (lineas.isEmpty()) throw new DatoInvalido("el pedido necesita al menos una línea");
    if (lineas.size() > MAXIMO_DE_LINEAS)
      throw new DatoInvalido("el pedido admite máximo " + MAXIMO_DE_LINEAS + " líneas");
    this.lineas = List.copyOf(lineas);
    this.total = calcularTotal(this.lineas);
    this.estado = Validar.presente(estado, "estado");
    this.version = version;
    this.creadoEn = Validar.presente(creadoEn, "creadoEn");
    this.actualizadoEn = Validar.presente(actualizadoEn, "actualizadoEn");
    this.historial = new ArrayList<>(historial);
  }

  public static Pedido crear(
      ClienteId clienteId, TiendaId tiendaId, List<LineaPedido> lineas, Instant ahora) {
    var pedido =
        new Pedido(
            PedidoId.nuevo(), clienteId, tiendaId, lineas, EstadoPedido.CREADO, 1, ahora, ahora,
            List.of(new CambioDeEstado(EstadoPedido.CREADO, 1, ahora)));
    pedido.registrar(
        new PedidoCreado(
            UUID.randomUUID(), pedido.id, 1, ahora, clienteId, tiendaId, pedido.lineas,
            pedido.total));
    return pedido;
  }

  public static Pedido reconstituir(
      PedidoId id,
      ClienteId clienteId,
      TiendaId tiendaId,
      List<LineaPedido> lineas,
      EstadoPedido estado,
      long version,
      Instant creadoEn,
      Instant actualizadoEn,
      List<CambioDeEstado> historial) {
    return new Pedido(
        id, clienteId, tiendaId, lineas, estado, version, creadoEn, actualizadoEn, historial);
  }

  public void cambiarEstado(EstadoPedido nuevo, Instant ahora) {
    Validar.presente(nuevo, "estado");
    if (!estado.puedePasarA(nuevo))
      throw new TransicionInvalida("No se puede pasar de " + estado + " a " + nuevo);
    var anterior = estado;
    estado = nuevo;
    version++;
    actualizadoEn = ahora;
    historial.add(new CambioDeEstado(nuevo, version, ahora));
    registrar(
        new EstadoCambiado(UUID.randomUUID(), id, version, ahora, tiendaId, anterior, nuevo));
  }

  public List<EventoDeDominio> extraerEventos() {
    var eventos = List.copyOf(eventosPendientes);
    eventosPendientes.clear();
    return eventos;
  }

  private void registrar(EventoDeDominio evento) {
    eventosPendientes.add(evento);
  }

  private static Dinero calcularTotal(List<LineaPedido> lineas) {
    var moneda = lineas.getFirst().precioUnitario().moneda();
    return lineas.stream().map(LineaPedido::subtotal).reduce(Dinero.cero(moneda), Dinero::sumar);
  }

  public PedidoId id() { return id; }
  public ClienteId clienteId() { return clienteId; }
  public TiendaId tiendaId() { return tiendaId; }
  public List<LineaPedido> lineas() { return lineas; }
  public Dinero total() { return total; }
  public EstadoPedido estado() { return estado; }
  public long version() { return version; }
  public Instant creadoEn() { return creadoEn; }
  public Instant actualizadoEn() { return actualizadoEn; }
  public List<CambioDeEstado> historial() { return Collections.unmodifiableList(historial); }
}
