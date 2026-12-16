package com.pedidos.servicio.adaptador.entrada.rest;

import com.pedidos.aplicacion.error.ClaveDeIdempotenciaInvalida;
import com.pedidos.aplicacion.error.ClaveDeIdempotenciaReutilizada;
import com.pedidos.aplicacion.error.ConflictoDeVersion;
import com.pedidos.aplicacion.error.PedidoNoEncontrado;
import com.pedidos.dominio.comun.DatoInvalido;
import com.pedidos.dominio.comun.TransicionInvalida;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
class ManejadorDeErrores extends ResponseEntityExceptionHandler {
  private static final Logger log = LoggerFactory.getLogger(ManejadorDeErrores.class);

  @ExceptionHandler(DatoInvalido.class)
  ProblemDetail datoInvalido(DatoInvalido e) {
    return problema(HttpStatus.BAD_REQUEST, "DATO_INVALIDO", e.getMessage());
  }

  @ExceptionHandler(ClaveDeIdempotenciaInvalida.class)
  ProblemDetail claveInvalida(ClaveDeIdempotenciaInvalida e) {
    return problema(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_INVALIDA", e.getMessage());
  }

  @ExceptionHandler(ClaveDeIdempotenciaReutilizada.class)
  ProblemDetail claveReutilizada(ClaveDeIdempotenciaReutilizada e) {
    return problema(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_KEY_REUTILIZADA", e.getMessage());
  }

  @ExceptionHandler(TransicionInvalida.class)
  ProblemDetail transicion(TransicionInvalida e) {
    return problema(HttpStatus.UNPROCESSABLE_ENTITY, "TRANSICION_INVALIDA", e.getMessage());
  }

  @ExceptionHandler(PedidoNoEncontrado.class)
  ProblemDetail noEncontrado(PedidoNoEncontrado e) {
    return problema(HttpStatus.NOT_FOUND, "PEDIDO_NO_ENCONTRADO", e.getMessage());
  }

  @ExceptionHandler(ConflictoDeVersion.class)
  ResponseEntity<ProblemDetail> conflicto(ConflictoDeVersion e) {
    var p = problema(HttpStatus.CONFLICT, "CONFLICTO_DE_VERSION", e.getMessage());
    p.setProperty("versionActual", e.versionActual());
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .header(HttpHeaders.ETAG, PedidosController.VersionHttp.etag(e.versionActual())).body(p);
  }

  @ExceptionHandler(PedidosController.FaltaIfMatch.class)
  ProblemDetail faltaIfMatch(PedidosController.FaltaIfMatch e) {
    return problema(HttpStatus.PRECONDITION_REQUIRED, "FALTA_IF_MATCH", e.getMessage());
  }

  @ExceptionHandler(Exception.class)
  ProblemDetail inesperado(Exception e) {
    log.error("error no controlado", e);
    return problema(HttpStatus.INTERNAL_SERVER_ERROR, "ERROR_INTERNO", "Error interno");
  }

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    var respuesta = super.handleExceptionInternal(ex, body, headers, status, request);
    if (respuesta != null && respuesta.getBody() instanceof ProblemDetail p) {
      p.setType(URI.create("urn:pedidos:error:SOLICITUD_INVALIDA"));
      p.setProperty("codigo", "SOLICITUD_INVALIDA");
    }
    return respuesta;
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      org.springframework.web.bind.MethodArgumentNotValidException ex, HttpHeaders headers,
      HttpStatusCode status, WebRequest request) {
    var p = problema(HttpStatus.BAD_REQUEST, "DATO_INVALIDO", "La solicitud tiene campos inválidos");
    p.setProperty("errores", ex.getBindingResult().getFieldErrors().stream()
        .map(f -> java.util.Map.of("campo", f.getField(), "mensaje", String.valueOf(f.getDefaultMessage()))).toList());
    return ResponseEntity.badRequest().body(p);
  }

  private static ProblemDetail problema(HttpStatus estado, String codigo, String detalle) {
    var p = ProblemDetail.forStatusAndDetail(estado, detalle);
    p.setType(URI.create("urn:pedidos:error:" + codigo));
    p.setTitle(estado.getReasonPhrase());
    p.setProperty("codigo", codigo);
    return p;
  }
}
