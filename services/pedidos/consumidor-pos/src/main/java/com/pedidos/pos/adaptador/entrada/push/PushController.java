package com.pedidos.pos.adaptador.entrada.push;

import com.pedidos.pos.aplicacion.SincronizarEstadoConPos;
import com.pedidos.pos.aplicacion.SistemaPos.PosNoDisponible;
import com.pedidos.pos.dominio.MensajeInvalido;
import java.util.Base64;
import java.util.Map;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.slf4j.Logger;
import org.springframework.beans.factory.ObjectProvider;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PushController {
  private static final Logger log = LoggerFactory.getLogger(PushController.class);

  private final TraductorDeEventos traductor;
  private final SincronizarEstadoConPos casoDeUso;
  private final Tracer tracer;
  private final Propagator propagador;

  public PushController(TraductorDeEventos traductor, SincronizarEstadoConPos casoDeUso,
      ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagador) {
    this.traductor = traductor;
    this.casoDeUso = casoDeUso;
    this.tracer = tracer.getIfAvailable(() -> Tracer.NOOP);
    this.propagador = propagador.getIfAvailable(() -> Propagator.NOOP);
  }

  public record SobrePush(Mensaje message, String subscription, Integer deliveryAttempt) {}

  public record Mensaje(String data, Map<String, String> attributes, String messageId, String orderingKey) {}

  // 204 = recibido, 400 = mensaje inválido (acaba en la DLQ), 503 = POS caído (Pub/Sub reintenta).
  @PostMapping("/pubsub")
  public ResponseEntity<Void> recibir(@RequestBody SobrePush sobre) {
    var atributos = sobre.message() == null || sobre.message().attributes() == null
        ? Map.<String, String>of() : sobre.message().attributes();
    var span = propagador.extract(atributos, (a, k) -> a.get(k)).name("orders.events procesar")
        .kind(Span.Kind.CONSUMER).tag("messaging.system", "gcp_pubsub")
        .tag("messaging.destination.name", "orders.events").start();
    try (var alcance = tracer.withSpan(span)) {
      var respuesta = procesar(sobre);
      span.tag("http.response.status_code", String.valueOf(respuesta.getStatusCode().value()));
      return respuesta;
    } finally {
      span.end();
    }
  }

  private ResponseEntity<Void> procesar(SobrePush sobre) {
    var intento = sobre.deliveryAttempt() == null ? 1 : sobre.deliveryAttempt();
    var messageId = sobre.message() == null ? null : sobre.message().messageId();
    try {
      if (sobre.message() == null || sobre.message().data() == null) {
        throw new MensajeInvalido("el sobre de push no trae message.data");
      }
      var evento = traductor.leer(Base64.getDecoder().decode(sobre.message().data()));
      var tipo = traductor.tipo(evento);
      if (!TraductorDeEventos.TIPO_ESTADO_CAMBIADO.equals(tipo)) {
        log.atInfo().addKeyValue("messageId", messageId).addKeyValue("tipo", tipo).log("tipo no aplica al POS, se ignora");
        return ResponseEntity.noContent().build();
      }
      var cambio = traductor.aCambioDeEstado(evento);
      var resultado = casoDeUso.procesar(cambio);
      log.atInfo().addKeyValue("resultado", resultado).addKeyValue("eventoId", cambio.eventoId())
          .addKeyValue("pedidoId", cambio.pedidoId()).addKeyValue("version", cambio.version())
          .addKeyValue("estadoNuevo", cambio.estadoNuevo()).addKeyValue("intento", intento)
          .log("cambio de estado procesado");
      return ResponseEntity.noContent().build();
    } catch (MensajeInvalido | IllegalArgumentException e) {
      log.atWarn().addKeyValue("messageId", messageId).addKeyValue("intento", intento)
          .addKeyValue("motivo", e.getMessage()).log("mensaje inválido, irá a la cola de errores");
      return ResponseEntity.badRequest().build();
    } catch (PosNoDisponible e) {
      log.atWarn().addKeyValue("messageId", messageId).addKeyValue("intento", intento)
          .addKeyValue("motivo", e.getMessage()).log("POS no disponible, Pub/Sub reintentará");
      return ResponseEntity.status(503).build();
    }
  }
}
