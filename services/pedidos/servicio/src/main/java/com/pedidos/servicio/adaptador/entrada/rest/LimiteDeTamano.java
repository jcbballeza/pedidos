package com.pedidos.servicio.adaptador.entrada.rest;

import com.pedidos.servicio.config.PropiedadesPedidos;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class LimiteDeTamano extends OncePerRequestFilter {
  private final int maximo;

  LimiteDeTamano(PropiedadesPedidos props) {
    this.maximo = props.api().tamanoMaximoBytes();
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain cadena)
      throws ServletException, IOException {
    if (req.getContentLengthLong() > maximo) {
      res.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
      res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
      res.getWriter().write("{\"type\":\"urn:pedidos:error:CUERPO_DEMASIADO_GRANDE\",\"status\":413,"
          + "\"codigo\":\"CUERPO_DEMASIADO_GRANDE\",\"detail\":\"El cuerpo supera " + maximo + " bytes\"}");
      return;
    }
    cadena.doFilter(req, res);
  }
}
