package com.pedidos.servicio.config;

import io.micrometer.observation.ObservationPredicate;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.mongo.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.observability.ContextProviderFactory;
import org.springframework.data.mongodb.observability.MongoObservationCommandListener;

@Configuration
class TrazasMongoConfig {
  static final String COMANDO_MONGO = "spring.data.mongodb.command";

  @Bean
  MongoClientSettingsBuilderCustomizer trazasDeMongo(ObservationRegistry registro) {
    return ajustes -> ajustes
        .contextProvider(ContextProviderFactory.create(registro))
        .addCommandListener(new MongoObservationCommandListener(registro));
  }

  @Bean
  ObservationPredicate mongoSoloDentroDeUnaTraza(ObjectProvider<Tracer> tracer) {
    return (nombre, contexto) -> !COMANDO_MONGO.equals(nombre) || hayTrazaActiva(tracer.getIfAvailable());
  }

  static boolean hayTrazaActiva(Tracer tracer) {
    return tracer != null && tracer.currentSpan() != null;
  }
}
