package com.pedidos.aplicacion.puerto.salida;

import com.pedidos.aplicacion.error.ConflictoDeVersion;
import com.pedidos.aplicacion.puerto.entrada.ConsultarPedidos.Filtro;
import com.pedidos.aplicacion.puerto.entrada.ConsultarPedidos.Pagina;
import com.pedidos.dominio.evento.EventoDeDominio;
import com.pedidos.dominio.pedido.Pedido;
import com.pedidos.dominio.pedido.PedidoId;
import java.util.List;
import java.util.Optional;

public interface RepositorioDePedidos {
  Optional<Pedido> buscar(PedidoId id);

  Pagina listar(Filtro filtro);

  Optional<RegistroDeIdempotencia> buscarIdempotencia(String clave);

  void guardarNuevo(Pedido pedido, List<EventoDeDominio> eventos, RegistroDeIdempotencia registro);

  void guardarCambio(Pedido pedido, long versionEsperada, List<EventoDeDominio> eventos);

  record RegistroDeIdempotencia(String clave, String huella, PedidoId pedidoId) {}

  final class ClaveYaRegistrada extends RuntimeException {
    public ClaveYaRegistrada(String clave) {
      super("Idempotency-Key ya registrada: " + clave);
    }
  }
}
