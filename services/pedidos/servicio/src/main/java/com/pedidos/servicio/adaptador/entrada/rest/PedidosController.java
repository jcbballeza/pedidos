package com.pedidos.servicio.adaptador.entrada.rest;

import com.pedidos.aplicacion.puerto.entrada.CambiarEstadoPedido;
import com.pedidos.aplicacion.puerto.entrada.ConsultarPedidos;
import com.pedidos.aplicacion.puerto.entrada.CrearPedido;
import com.pedidos.dominio.pedido.EstadoPedido;
import com.pedidos.dominio.pedido.Pedido;
import com.pedidos.dominio.pedido.PedidoId;
import com.pedidos.dominio.pedido.TiendaId;
import com.pedidos.servicio.adaptador.entrada.rest.Dtos.CambiarEstadoRequest;
import com.pedidos.servicio.adaptador.entrada.rest.Dtos.CrearPedidoRequest;
import com.pedidos.servicio.adaptador.entrada.rest.Dtos.ListaPedidosResponse;
import com.pedidos.servicio.adaptador.entrada.rest.Dtos.PedidoResponse;
import com.pedidos.dominio.comun.DatoInvalido;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.net.URI;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/pedidos")
@ConditionalOnProperty(prefix = "pedidos.api", name = "habilitada", havingValue = "true", matchIfMissing = true)
class PedidosController {
  private static final Logger log = LoggerFactory.getLogger(PedidosController.class);

  private final CrearPedido crearPedido;
  private final CambiarEstadoPedido cambiarEstado;
  private final ConsultarPedidos consultar;

  PedidosController(CrearPedido crearPedido, CambiarEstadoPedido cambiarEstado, ConsultarPedidos consultar) {
    this.crearPedido = crearPedido;
    this.cambiarEstado = cambiarEstado;
    this.consultar = consultar;
  }

  @PostMapping
  ResponseEntity<PedidoResponse> crear(
      @RequestHeader(name = "Idempotency-Key", required = false) String clave,
      @Valid @RequestBody CrearPedidoRequest req) {
    var resultado = crearPedido.crear(new CrearPedido.Comando(clave, req.clienteId(), req.tiendaId(), req.moneda(),
        req.lineas().stream().map(l -> new CrearPedido.Linea(l.sku(), l.cantidad(), l.precioUnitario().toPlainString())).toList()));
    var pedido = resultado.pedido();
    log.atInfo().addKeyValue("pedidoId", pedido.id().toString()).addKeyValue("repetido", resultado.repetido())
        .log(resultado.repetido() ? "pedido repetido por Idempotency-Key" : "pedido creado");
    return conVersion(ResponseEntity.created(URI.create("/pedidos/" + pedido.id())), pedido)
        .header("Idempotent-Replayed", String.valueOf(resultado.repetido()))
        .body(PedidoResponse.de(pedido));
  }

  @GetMapping
  ListaPedidosResponse listar(
      @RequestParam Optional<String> tiendaId,
      @RequestParam Optional<EstadoPedido> estado,
      @RequestParam(defaultValue = "50") int limite,
      @RequestParam Optional<String> cursor) {
    var filtro = new ConsultarPedidos.Filtro(tiendaId.map(TiendaId::new), estado, limite, cursor.map(CursorHttp::leer));
    var pagina = consultar.listar(filtro);
    return new ListaPedidosResponse(pagina.elementos().stream().map(PedidoResponse::de).toList(),
        pagina.siguiente().map(CursorHttp::escribir).orElse(null));
  }

  @GetMapping("/{id}")
  ResponseEntity<PedidoResponse> obtener(@PathVariable String id) {
    var pedido = consultar.obtener(PedidoId.de(id));
    return conVersion(ResponseEntity.ok(), pedido).body(PedidoResponse.de(pedido));
  }

  @PatchMapping("/{id}/estado")
  ResponseEntity<PedidoResponse> cambiarEstado(
      @PathVariable String id,
      @RequestHeader(name = "If-Match", required = false) String ifMatch,
      @Valid @RequestBody CambiarEstadoRequest req) {
    long version = VersionHttp.desdeIfMatch(ifMatch);
    var pedido = cambiarEstado.cambiar(new CambiarEstadoPedido.Comando(PedidoId.de(id), req.estado(), version));
    log.atInfo().addKeyValue("pedidoId", id).addKeyValue("estado", pedido.estado().name())
        .addKeyValue("version", pedido.version()).log("estado cambiado");
    return conVersion(ResponseEntity.ok(), pedido).body(PedidoResponse.de(pedido));
  }

  private static ResponseEntity.BodyBuilder conVersion(ResponseEntity.BodyBuilder r, Pedido p) {
    return r.eTag(VersionHttp.etag(p.version()));
  }

  static final class FaltaIfMatch extends RuntimeException {
    FaltaIfMatch() {
      super("Falta If-Match con la versión del pedido (ETag)");
    }
  }

  static final class CursorHttp {
    private CursorHttp() {}

    static String escribir(ConsultarPedidos.Cursor c) {
      var texto = c.creadoEn().toEpochMilli() + "_" + c.id();
      return Base64.getUrlEncoder().withoutPadding().encodeToString(texto.getBytes(StandardCharsets.UTF_8));
    }

    static ConsultarPedidos.Cursor leer(String valor) {
      try {
        var partes = new String(Base64.getUrlDecoder().decode(valor), StandardCharsets.UTF_8).split("_", 2);
        return new ConsultarPedidos.Cursor(Instant.ofEpochMilli(Long.parseLong(partes[0])), PedidoId.de(partes[1]));
      } catch (RuntimeException e) {
        throw new DatoInvalido("cursor inválido");
      }
    }
  }

  static final class VersionHttp {
    private VersionHttp() {}

    static String etag(long version) {
      return "\"" + version + "\"";
    }

    static long desdeIfMatch(String valor) {
      if (valor == null || valor.isBlank()) throw new FaltaIfMatch();
      var limpio = valor.trim().replaceFirst("^W/", "").replace("\"", "");
      try {
        return Long.parseLong(limpio);
      } catch (NumberFormatException e) {
        throw new FaltaIfMatch();
      }
    }
  }
}
