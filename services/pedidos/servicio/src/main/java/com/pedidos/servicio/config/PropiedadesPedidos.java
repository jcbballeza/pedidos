package com.pedidos.servicio.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "pedidos")
public record PropiedadesPedidos(Api api, Relay relay, PubSub pubsub, Seguridad seguridad) {
  public record Api(boolean habilitada, List<String> origenesCors, int tamanoMaximoBytes) {}

  public record Relay(boolean habilitado, long barridoMs) {}

  public record PubSub(String proyecto, String topico, String emulador) {}

  public record Seguridad(boolean oidcHabilitado) {}
}
