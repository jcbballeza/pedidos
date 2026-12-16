package com.pedidos.servicio.adaptador.mensajeria;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class Trazas {
  private final Tracer tracer;
  private final Propagator propagador;

  public Trazas(ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagador) {
    this.tracer = tracer.getIfAvailable(() -> Tracer.NOOP);
    this.propagador = propagador.getIfAvailable(() -> Propagator.NOOP);
  }

  public Map<String, String> contextoActual() {
    var portador = new HashMap<String, String>();
    var contexto = tracer.currentTraceContext().context();
    if (contexto != null) propagador.inject(contexto, portador, Map::put);
    return portador;
  }

  public Span iniciar(String nombre, Map<String, String> padre, Span.Kind tipo) {
    return propagador.extract(padre, (p, k) -> p.get(k)).name(nombre).kind(tipo).start();
  }

  public Tracer.SpanInScope activar(Span span) {
    return tracer.withSpan(span);
  }
}
