package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenServicioAuthenticationManagerTest {

    private final TokenServicioAuthenticationManager manager = new TokenServicioAuthenticationManager("secreto");

    @Test
    void tokenCorrectoQuedaAutenticado() {
        StepVerifier.create(manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated("app", "secreto")))
                .assertNext(auth -> {
                    assertThat(auth.isAuthenticated()).isTrue();
                    assertThat(auth.getCredentials()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void tokenIncorrectoOVacioFalla() {
        StepVerifier.create(manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated("app", "secreta")))
                .expectError(BadCredentialsException.class).verify();
        StepVerifier.create(manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated("app", "")))
                .expectError(BadCredentialsException.class).verify();
    }

    @Test
    void noArrancaSinTokenConfigurado() {
        assertThatThrownBy(() -> new TokenServicioAuthenticationManager("  "))
                .isInstanceOf(IllegalStateException.class);
    }
}
