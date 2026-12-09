package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/**
 * Compara el token recibido con APP_TOKEN_SERVICIO en tiempo constante. Se comparan los SHA-256 de ambos
 * para que la duración tampoco dependa de la longitud del token esperado.
 */
@Component
public class TokenServicioAuthenticationManager implements ReactiveAuthenticationManager {

    private final byte[] huellaEsperada;

    public TokenServicioAuthenticationManager(@Value("${app.seguridad.token-servicio}") String tokenServicio) {
        if (tokenServicio == null || tokenServicio.isBlank()) {
            throw new IllegalStateException("APP_TOKEN_SERVICIO no está configurado");
        }
        this.huellaEsperada = sha256(tokenServicio);
    }

    @Override
    public Mono<Authentication> authenticate(Authentication authentication) {
        Object credenciales = authentication.getCredentials();
        String token = credenciales == null ? "" : credenciales.toString();
        if (token.isEmpty() || !MessageDigest.isEqual(huellaEsperada, sha256(token))) {
            return Mono.error(new BadCredentialsException("Token de servicio inválido"));
        }
        return Mono.just(UsernamePasswordAuthenticationToken.authenticated(authentication.getPrincipal(), null, List.of()));
    }

    private static byte[] sha256(String valor) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en la JVM", e);
        }
    }
}
