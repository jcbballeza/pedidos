package com.pedidos.pos.adaptador.entrada.push;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class ErroresInesperados {
  private static final Logger log = LoggerFactory.getLogger(ErroresInesperados.class);

  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<Void> ilegible(HttpMessageNotReadableException e) {
    log.atWarn().addKeyValue("motivo", e.getMostSpecificCause().getMessage()).log("sobre de push ilegible");
    return ResponseEntity.badRequest().build();
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<Void> inesperado(Exception e) {
    log.atError().setCause(e).addKeyValue("error", e.toString()).log("error inesperado, Pub/Sub reintentará");
    return ResponseEntity.internalServerError().build();
  }
}
