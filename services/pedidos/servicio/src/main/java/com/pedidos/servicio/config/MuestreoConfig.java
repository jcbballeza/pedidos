package com.pedidos.servicio.config;

import io.opentelemetry.sdk.trace.samplers.Sampler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class MuestreoConfig {
  @Bean
  Sampler muestreo(@Value("${management.tracing.sampling.probability:1.0}") double probabilidad) {
    var porTraza = Sampler.traceIdRatioBased(probabilidad);
    return Sampler.parentBasedBuilder(porTraza).setRemoteParentNotSampled(porTraza).build();
  }
}
