package com.pedidos.aplicacion;

import com.pedidos.aplicacion.error.ConflictoDeVersion;
import com.pedidos.aplicacion.puerto.entrada.ConsultarPedidos.Filtro;
import com.pedidos.aplicacion.puerto.entrada.ConsultarPedidos.Pagina;
import com.pedidos.aplicacion.puerto.salida.RepositorioDePedidos;
import com.pedidos.dominio.evento.EventoDeDominio;
import com.pedidos.dominio.pedido.Pedido;
import com.pedidos.dominio.pedido.PedidoId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class RepositorioEnMemoria implements RepositorioDePedidos {
  public final Map<PedidoId, Pedido> pedidos = new HashMap<>();
  public final Map<PedidoId, Long> versiones = new HashMap<>();
  public final Map<String, RegistroDeIdempotencia> claves = new HashMap<>();
  public final List<EventoDeDominio> outbox = new ArrayList<>();

  public RegistroDeIdempotencia carreraPendiente;

  @Override
  public Optional<Pedido> buscar(PedidoId id) {
    return Optional.ofNullable(pedidos.get(id));
  }

  @Override
  public Pagina listar(Filtro filtro) {
    var orden = java.util.Comparator.comparing(Pedido::creadoEn).thenComparing(p -> p.id().toString()).reversed();
    var encontrados = pedidos.values().stream()
        .filter(p -> filtro.tiendaId().map(t -> t.equals(p.tiendaId())).orElse(true))
        .filter(p -> filtro.estado().map(e -> e == p.estado()).orElse(true))
        .filter(p -> filtro.despuesDe().map(c -> p.creadoEn().isBefore(c.creadoEn())
            || (p.creadoEn().equals(c.creadoEn()) && p.id().toString().compareTo(c.id().toString()) < 0)).orElse(true))
        .sorted(orden)
        .limit(filtro.limite() + 1L)
        .toList();
    return Pagina.de(encontrados, filtro.limite());
  }

  @Override
  public Optional<RegistroDeIdempotencia> buscarIdempotencia(String clave) {
    return Optional.ofNullable(claves.get(clave));
  }

  @Override
  public void guardarNuevo(Pedido pedido, List<EventoDeDominio> eventos, RegistroDeIdempotencia registro) {
    if (carreraPendiente != null) {
      claves.put(carreraPendiente.clave(), carreraPendiente);
      carreraPendiente = null;
    }
    if (claves.containsKey(registro.clave())) throw new ClaveYaRegistrada(registro.clave());
    claves.put(registro.clave(), registro);
    pedidos.put(pedido.id(), pedido);
    versiones.put(pedido.id(), pedido.version());
    outbox.addAll(eventos);
  }

  @Override
  public void guardarCambio(Pedido pedido, long versionEsperada, List<EventoDeDominio> eventos) {
    long actual = versiones.get(pedido.id());
    if (actual != versionEsperada) throw new ConflictoDeVersion(versionEsperada, actual);
    pedidos.put(pedido.id(), pedido);
    versiones.put(pedido.id(), pedido.version());
    outbox.addAll(eventos);
  }
}
