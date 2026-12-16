package com.pedidos.servicio.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.sdk.trace.samplers.SamplingDecision;
import java.util.List;
import org.junit.jupiter.api.Test;

class MuestreoConfigTest {
  private static final String TRAZA = "4bf92f3577b34da6a3ce929d0e0e4736";

  private static Context padreRemoto(TraceFlags banderas) {
    var padre = SpanContext.createFromRemoteParent(TRAZA, "00f067aa0ba902b7", banderas, TraceState.getDefault());
    return Context.root().with(Span.wrap(padre));
  }

  private static SamplingDecision decision(double probabilidad, TraceFlags banderas) {
    return new MuestreoConfig().muestreo(probabilidad)
        .shouldSample(padreRemoto(banderas), TRAZA, "GET /pedidos", SpanKind.SERVER, Attributes.empty(), List.of())
        .getDecision();
  }

  @Test
  void muestreaAunqueElEncabezadoDigaQueNo() {
    assertThat(decision(1.0, TraceFlags.getDefault())).isEqualTo(SamplingDecision.RECORD_AND_SAMPLE);
  }

  @Test
  void respetaLaProbabilidadConfigurada() {
    assertThat(decision(0.0, TraceFlags.getDefault())).isEqualTo(SamplingDecision.DROP);
  }

  @Test
  void siElOrigenYaMuestreoContinuaLaTraza() {
    assertThat(decision(0.0, TraceFlags.getSampled())).isEqualTo(SamplingDecision.RECORD_AND_SAMPLE);
  }
}
