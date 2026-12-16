package com.pedidos.aplicacion.servicio;

import com.pedidos.aplicacion.error.ClaveDeIdempotenciaInvalida;
import com.pedidos.aplicacion.error.ClaveDeIdempotenciaReutilizada;
import com.pedidos.aplicacion.error.ConflictoDeVersion;
import com.pedidos.aplicacion.error.PedidoNoEncontrado;
import com.pedidos.aplicacion.puerto.entrada.CambiarEstadoPedido;
import com.pedidos.aplicacion.puerto.entrada.ConsultarPedidos;
import com.pedidos.aplicacion.puerto.entrada.CrearPedido;
import com.pedidos.aplicacion.puerto.salida.RepositorioDePedidos;
import com.pedidos.aplicacion.puerto.salida.RepositorioDePedidos.ClaveYaRegistrada;
import com.pedidos.aplicacion.puerto.salida.RepositorioDePedidos.RegistroDeIdempotencia;
import com.pedidos.dominio.pedido.Cantidad;
import com.pedidos.dominio.pedido.ClienteId;
import com.pedidos.dominio.pedido.Dinero;
import com.pedidos.dominio.pedido.LineaPedido;
import com.pedidos.dominio.pedido.Pedido;
import com.pedidos.dominio.pedido.PedidoId;
import com.pedidos.dominio.pedido.Sku;
import com.pedidos.dominio.pedido.TiendaId;
import java.time.Clock;
import java.util.List;
import java.util.regex.Pattern;

public final class ServicioDePedidos implements CrearPedido, CambiarEstadoPedido, ConsultarPedidos {
  private static final Pattern CLAVE = Pattern.compile("[A-Za-z0-9._:-]{8,128}");

  private final RepositorioDePedidos repositorio;
  private final Clock reloj;

  public ServicioDePedidos(RepositorioDePedidos repositorio, Clock reloj) {
    this.repositorio = repositorio;
    this.reloj = reloj;
  }

  @Override
  public Resultado crear(CrearPedido.Comando c) {
    if (c.claveIdempotencia() == null || !CLAVE.matcher(c.claveIdempotencia()).matches())
      throw new ClaveDeIdempotenciaInvalida();

    var cliente = new ClienteId(c.clienteId());
    var tienda = new TiendaId(c.tiendaId());
    var moneda = c.moneda() == null ? "MXN" : c.moneda();
    List<LineaPedido> lineas = c.lineas().stream()
        .map(l -> new LineaPedido(new Sku(l.sku()), new Cantidad(l.cantidad()), Dinero.de(l.precioUnitario(), moneda)))
        .toList();
    var huella = Huella.de(cliente, tienda, lineas);

    var previo = repositorio.buscarIdempotencia(c.claveIdempotencia());
    if (previo.isPresent()) return repetido(previo.get(), huella);

    var pedido = Pedido.crear(cliente, tienda, lineas, reloj.instant());
    try {
      repositorio.guardarNuevo(pedido, pedido.extraerEventos(),
          new RegistroDeIdempotencia(c.claveIdempotencia(), huella, pedido.id()));
      return new Resultado(pedido, false);
    } catch (ClaveYaRegistrada carrera) {
      var ganador = repositorio.buscarIdempotencia(c.claveIdempotencia()).orElseThrow(() -> carrera);
      return repetido(ganador, huella);
    }
  }

  private Resultado repetido(RegistroDeIdempotencia registro, String huella) {
    if (!registro.huella().equals(huella)) throw new ClaveDeIdempotenciaReutilizada();
    return new Resultado(obtener(registro.pedidoId()), true);
  }

  @Override
  public Pedido cambiar(CambiarEstadoPedido.Comando c) {
    var pedido = obtener(c.pedidoId());
    if (pedido.version() != c.versionEsperada())
      throw new ConflictoDeVersion(c.versionEsperada(), pedido.version());
    pedido.cambiarEstado(c.estado(), reloj.instant());
    repositorio.guardarCambio(pedido, c.versionEsperada(), pedido.extraerEventos());
    return pedido;
  }

  @Override
  public Pedido obtener(PedidoId id) {
    return repositorio.buscar(id).orElseThrow(() -> new PedidoNoEncontrado(id.toString()));
  }

  @Override
  public Pagina listar(Filtro filtro) {
    return repositorio.listar(filtro);
  }
}
