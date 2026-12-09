package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.exception;

import co.condorsal.reembolsos.domain.model.exception.CampoInvalidoException;
import co.condorsal.reembolsos.domain.model.exception.CampoObligatorioException;
import co.condorsal.reembolsos.domain.model.exception.ClaveIdempotenciaReutilizadaException;
import co.condorsal.reembolsos.domain.model.exception.RecursoDuplicadoException;
import co.condorsal.reembolsos.domain.model.exception.RecursoNoEncontradoException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import reactor.core.publisher.Mono;

import java.time.Instant;

/** Único traductor de errores a HTTP. Los mensajes de dominio no contienen datos sensibles. */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    static final String MENSAJE_SOLICITUD_INVALIDA =
            "La solicitud es inválida: el cuerpo está vacío, no es un JSON válido o tiene parámetros incorrectos";
    static final String MENSAJE_ERROR_INTERNO = "Ocurrió un error interno en el servidor";

    @ExceptionHandler(CampoObligatorioException.class)
    public Mono<ResponseEntity<ErrorResponse>> handleCampoObligatorio(CampoObligatorioException ex, ServerWebExchange exchange) {
        log.warn("Campos obligatorios faltantes: {}", ex.getMessage());
        return responder(HttpStatus.BAD_REQUEST, ex.getMessage(), exchange);
    }

    @ExceptionHandler(CampoInvalidoException.class)
    public Mono<ResponseEntity<ErrorResponse>> handleCampoInvalido(CampoInvalidoException ex, ServerWebExchange exchange) {
        log.warn("Campos inválidos: {}", ex.getMessage());
        return responder(HttpStatus.BAD_REQUEST, ex.getMessage(), exchange);
    }

    @ExceptionHandler(RecursoNoEncontradoException.class)
    public Mono<ResponseEntity<ErrorResponse>> handleNoEncontrado(RecursoNoEncontradoException ex, ServerWebExchange exchange) {
        log.warn("Recurso no encontrado: {}", ex.getMessage());
        return responder(HttpStatus.NOT_FOUND, ex.getMessage(), exchange);
    }

    @ExceptionHandler(RecursoDuplicadoException.class)
    public Mono<ResponseEntity<ErrorResponse>> handleDuplicado(RecursoDuplicadoException ex, ServerWebExchange exchange) {
        log.warn("Recurso duplicado: {}", ex.getMessage());
        return responder(HttpStatus.CONFLICT, ex.getMessage(), exchange);
    }

    @ExceptionHandler(ClaveIdempotenciaReutilizadaException.class)
    public Mono<ResponseEntity<ErrorResponse>> handleClaveReutilizada(ClaveIdempotenciaReutilizadaException ex,
                                                                      ServerWebExchange exchange) {
        log.warn("Idempotency-Key reutilizada con otra solicitud en {}", exchange.getRequest().getPath().value());
        return responder(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), exchange);
    }

    /** Body ausente, JSON inválido, enum o fecha inválidos, decimal en valorFactura. El detalle puede traer datos del cuerpo: no se registra. */
    @ExceptionHandler(ServerWebInputException.class)
    public Mono<ResponseEntity<ErrorResponse>> handleEntradaInvalida(ServerWebInputException ex, ServerWebExchange exchange) {
        log.warn("Solicitud inválida en {}", exchange.getRequest().getPath().value());
        return responder(HttpStatus.BAD_REQUEST, MENSAJE_SOLICITUD_INVALIDA, exchange);
    }

    /** 405, 415, 406…: conservar su código. */
    @ExceptionHandler(ResponseStatusException.class)
    public Mono<ResponseEntity<ErrorResponse>> handleResponseStatus(ResponseStatusException ex, ServerWebExchange exchange) {
        HttpStatusCode status = ex.getStatusCode();
        log.warn("Error HTTP {} en {}", status.value(), exchange.getRequest().getPath().value());
        return responder(status, razon(status), exchange);
    }

    @ExceptionHandler(Exception.class)
    public Mono<ResponseEntity<ErrorResponse>> handleGenerico(Exception ex, ServerWebExchange exchange) {
        log.error("Error no controlado en {}", exchange.getRequest().getPath().value(), ex);
        return responder(HttpStatus.INTERNAL_SERVER_ERROR, MENSAJE_ERROR_INTERNO, exchange);
    }

    private static Mono<ResponseEntity<ErrorResponse>> responder(HttpStatusCode status, String mensaje,
                                                                 ServerWebExchange exchange) {
        ErrorResponse body = new ErrorResponse(status.value(), razon(status), mensaje,
                exchange.getRequest().getPath().value(), Instant.now());
        return Mono.just(ResponseEntity.status(status).body(body));
    }

    private static String razon(HttpStatusCode status) {
        HttpStatus httpStatus = HttpStatus.resolve(status.value());
        return httpStatus != null ? httpStatus.getReasonPhrase() : String.valueOf(status.value());
    }
}
