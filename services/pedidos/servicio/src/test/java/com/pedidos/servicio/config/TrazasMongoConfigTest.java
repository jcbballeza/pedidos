package com.pedidos.servicio.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationPredicate;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class TrazasMongoConfigTest {
  private final Observation.Context contexto = new Observation.Context();

  private ObservationPredicate predicadoCon(Tracer tracer) {
    var fabrica = new StaticListableBeanFactory();
    fabrica.addBean("tracer", tracer);
    return new TrazasMongoConfig().mongoSoloDentroDeUnaTraza(fabrica.getBeanProvider(Tracer.class));
  }

  @Test
  void descartaComandosDeMongoFueraDeUnaTraza() {
    var predicado = predicadoCon(mock(Tracer.class));

    assertThat(predicado.test(TrazasMongoConfig.COMANDO_MONGO, contexto)).isFalse();
    assertThat(predicado.test("http.server.requests", contexto)).isTrue();
  }

  @Test
  void conservaComandosDeMongoDentroDeUnaTraza() {
    var tracer = mock(Tracer.class);
    when(tracer.currentSpan()).thenReturn(Span.NOOP);

    assertThat(predicadoCon(tracer).test(TrazasMongoConfig.COMANDO_MONGO, contexto)).isTrue();
  }
}
