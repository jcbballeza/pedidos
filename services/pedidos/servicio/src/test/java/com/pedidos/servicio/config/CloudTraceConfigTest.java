package com.pedidos.servicio.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import java.net.URI;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;

class CloudTraceConfigTest {
  private final GoogleCredentials credenciales =
      GoogleCredentials.create(new AccessToken("token-de-prueba", Date.from(Instant.now().plusSeconds(3600))));
  private final URI destino = URI.create("https://telemetry.googleapis.com/v1/traces");

  @Test
  void agregaElTokenYElProyecto() {
    var encabezados = CloudTraceConfig.encabezados(credenciales, destino, "proyecto-x");

    assertThat(encabezados)
        .containsEntry("Authorization", "Bearer token-de-prueba")
        .containsEntry("x-goog-user-project", "proyecto-x");
  }

  @Test
  void sinProyectoSoloMandaElToken() {
    var encabezados = CloudTraceConfig.encabezados(credenciales, destino, "");

    assertThat(encabezados).containsOnlyKeys("Authorization");
  }
}
