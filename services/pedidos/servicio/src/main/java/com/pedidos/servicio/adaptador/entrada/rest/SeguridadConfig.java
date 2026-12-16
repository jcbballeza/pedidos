package com.pedidos.servicio.adaptador.entrada.rest;

import com.pedidos.servicio.config.PropiedadesPedidos;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
class SeguridadConfig {
  static final String LEER = "SCOPE_pedidos.leer";
  static final String ESCRIBIR = "SCOPE_pedidos.escribir";

  @Bean
  SecurityFilterChain seguridad(HttpSecurity http, PropiedadesPedidos props) throws Exception {
    http.csrf(c -> c.disable())
        .cors(Customizer.withDefaults())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .headers(h -> h.contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'")));

    if (props.seguridad().oidcHabilitado()) {
      http.authorizeHttpRequests(a -> a
              .requestMatchers("/health/**").permitAll()
              .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
              .requestMatchers(HttpMethod.GET, "/pedidos/**").hasAuthority(LEER)
              .requestMatchers(HttpMethod.POST, "/pedidos").hasAuthority(ESCRIBIR)
              .requestMatchers(HttpMethod.PATCH, "/pedidos/*/estado").hasAuthority(ESCRIBIR)
              .anyRequest().denyAll())
          .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()));
    } else {
      http.authorizeHttpRequests(a -> a.anyRequest().permitAll());
    }
    return http.build();
  }

  @Bean
  CorsConfigurationSource corsConfigurationSource(PropiedadesPedidos props) {
    var c = new CorsConfiguration();
    c.setAllowedOriginPatterns(props.api().origenesCors());
    c.setAllowedMethods(List.of("GET", "POST", "PATCH", "OPTIONS"));
    c.setAllowedHeaders(List.of("Content-Type", "Authorization", "Idempotency-Key", "If-Match", "x-api-key"));
    c.setExposedHeaders(List.of("ETag", "Location", "Idempotent-Replayed"));
    c.setMaxAge(3600L);
    var fuente = new UrlBasedCorsConfigurationSource();
    fuente.registerCorsConfiguration("/**", c);
    return fuente;
  }
}
