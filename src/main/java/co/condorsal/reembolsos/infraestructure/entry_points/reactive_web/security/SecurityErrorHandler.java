package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.security;

import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.exception.ErrorResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

/** 401/403 con el mismo ErrorResponse del resto de la API (ocurren antes del controller). */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecurityErrorHandler implements ServerAuthenticationEntryPoint, ServerAccessDeniedHandler {

    static final String MENSAJE_NO_AUTENTICADO =
            "Se requiere autenticación: envíe un token de servicio válido en el encabezado Authorization (Bearer)";
    static final String MENSAJE_SIN_PERMISOS = "No tiene permisos para realizar esta operación";

    private final JsonMapper jsonMapper;

    @Override
    public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException ex) {
        log.warn("Solicitud no autenticada a {} {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath().value());
        exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        return responder(exchange, HttpStatus.UNAUTHORIZED, MENSAJE_NO_AUTENTICADO);
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException ex) {
        log.warn("Acceso denegado a {} {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath().value());
        return responder(exchange, HttpStatus.FORBIDDEN, MENSAJE_SIN_PERMISOS);
    }

    private Mono<Void> responder(ServerWebExchange exchange, HttpStatus status, String mensaje) {
        ErrorResponse body = new ErrorResponse(status.value(), status.getReasonPhrase(), mensaje,
                exchange.getRequest().getPath().value(), Instant.now());
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return response.writeWith(Mono.fromSupplier(() ->
                response.bufferFactory().wrap(jsonMapper.writeValueAsBytes(body))));
    }
}
