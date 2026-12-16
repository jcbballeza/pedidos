package com.pedidos.servicio.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import org.springframework.boot.logging.structured.StructuredLogFormatter;

public class FormatoCloudLogging implements StructuredLogFormatter<ILoggingEvent> {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String PROYECTO = proyecto();

  @Override
  public String format(ILoggingEvent e) {
    var campos = new LinkedHashMap<String, Object>();
    campos.put("severity", severidad(e.getLevel()));
    campos.put("message", e.getFormattedMessage());
    campos.put("timestamp", e.getInstant().toString());
    campos.put("logger", e.getLoggerName());
    if (e.getKeyValuePairs() != null) e.getKeyValuePairs().forEach(kv -> campos.put(kv.key, kv.value));
    var mdc = e.getMDCPropertyMap();
    campos.putAll(mdc);
    var traceId = mdc.get("traceId");
    if (traceId != null && PROYECTO != null) {
      campos.put("logging.googleapis.com/trace", "projects/" + PROYECTO + "/traces/" + traceId);
      campos.put("logging.googleapis.com/spanId", mdc.get("spanId"));
    }
    if (e.getThrowableProxy() != null) campos.put("stack_trace", ThrowableProxyUtil.asString(e.getThrowableProxy()));
    try {
      return JSON.writeValueAsString(campos) + "\n";
    } catch (JsonProcessingException ex) {
      return "{\"severity\":\"ERROR\",\"message\":\"no se pudo serializar el log\"}\n";
    }
  }

  private static String proyecto() {
    var variable = System.getenv("GOOGLE_CLOUD_PROJECT");
    if (variable != null && !variable.isBlank()) return variable;
    if (System.getenv("K_SERVICE") == null) return null;
    try {
      var cliente = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
      var solicitud = HttpRequest.newBuilder(URI.create("http://metadata.google.internal/computeMetadata/v1/project/project-id"))
          .header("Metadata-Flavor", "Google").timeout(Duration.ofSeconds(1)).build();
      var respuesta = cliente.send(solicitud, HttpResponse.BodyHandlers.ofString());
      return respuesta.statusCode() == 200 ? respuesta.body().trim() : null;
    } catch (Exception ex) {
      return null;
    }
  }

  private static String severidad(Level nivel) {
    return switch (nivel.toInt()) {
      case Level.ERROR_INT -> "ERROR";
      case Level.WARN_INT -> "WARNING";
      case Level.INFO_INT -> "INFO";
      default -> "DEBUG";
    };
  }
}
