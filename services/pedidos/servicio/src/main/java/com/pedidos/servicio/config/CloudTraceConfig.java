package com.pedidos.servicio.config;

import com.google.auth.oauth2.GoogleCredentials;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnExpression("'${K_SERVICE:}' != '' or '${CLOUD_TRACE:false}' == 'true'")
class CloudTraceConfig {
  @Bean
  SpanExporter cloudTrace(
      @Value("${pedidos.trazas.destino:https://telemetry.googleapis.com/v1/traces}") String destino,
      @Value("${GOOGLE_CLOUD_PROJECT:}") String proyecto) throws IOException {
    var credenciales = GoogleCredentials.getApplicationDefault()
        .createScoped("https://www.googleapis.com/auth/cloud-platform");
    var uri = URI.create(destino);
    return OtlpHttpSpanExporter.builder()
        .setEndpoint(destino)
        .setHeaders(() -> encabezados(credenciales, uri, proyecto))
        .build();
  }

  static Map<String, String> encabezados(GoogleCredentials credenciales, URI uri, String proyecto) {
    var encabezados = new HashMap<String, String>();
    try {
      credenciales.getRequestMetadata(uri).forEach((nombre, valores) -> encabezados.put(nombre, String.join(",", valores)));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    if (!proyecto.isBlank()) encabezados.putIfAbsent("x-goog-user-project", proyecto);
    return encabezados;
  }
}
