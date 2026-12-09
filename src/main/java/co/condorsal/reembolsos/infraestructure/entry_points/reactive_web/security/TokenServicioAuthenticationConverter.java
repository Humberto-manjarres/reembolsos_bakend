package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.security;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Extrae el token de "Authorization: Bearer <token>". Sin encabezado → vacío (la autorización responde 401). */
@Component
public class TokenServicioAuthenticationConverter implements ServerAuthenticationConverter {

    static final String PREFIJO_BEARER = "Bearer ";
    static final String PRINCIPAL = "app-asegurados";

    @Override
    public Mono<Authentication> convert(ServerWebExchange exchange) {
        String encabezado = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (encabezado == null || !encabezado.regionMatches(true, 0, PREFIJO_BEARER, 0, PREFIJO_BEARER.length())) {
            return Mono.empty();
        }
        String token = encabezado.substring(PREFIJO_BEARER.length()).trim();
        return Mono.just(UsernamePasswordAuthenticationToken.unauthenticated(PRINCIPAL, token));
    }
}
