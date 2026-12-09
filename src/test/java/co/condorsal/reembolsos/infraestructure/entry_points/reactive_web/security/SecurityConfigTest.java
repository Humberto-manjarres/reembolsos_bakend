package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.security;

import co.condorsal.reembolsos.application.TransformerConfig;
import co.condorsal.reembolsos.domain.model.acumulado.ResumenAcumulado;
import co.condorsal.reembolsos.domain.model.reembolso.Reembolso;
import co.condorsal.reembolsos.domain.usecase.acumulado.AcumuladoUseCase;
import co.condorsal.reembolsos.domain.usecase.reembolso.ReembolsoUseCase;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.acumulado.AcumuladoController;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.reembolso.ReembolsoController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Cadena de seguridad real con los controllers reales; los casos de uso son mocks. */
@WebFluxTest(controllers = {ReembolsoController.class, AcumuladoController.class},
        properties = "app.seguridad.token-servicio=token-de-prueba")
@Import({SecurityConfig.class, TokenServicioAuthenticationConverter.class, TokenServicioAuthenticationManager.class,
        SecurityErrorHandler.class, TransformerConfig.class})
class SecurityConfigTest {

    private static final String BEARER_VALIDO = "Bearer token-de-prueba";

    @Autowired private WebTestClient webTestClient;
    @MockitoBean private ReembolsoUseCase reembolsoUseCase;
    @MockitoBean private AcumuladoUseCase acumuladoUseCase;

    @Test
    void sinTokenResponde401ConErrorResponse() {
        webTestClient.get().uri("/reembolsos/RB-0001").exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.message").isEqualTo(SecurityErrorHandler.MENSAJE_NO_AUTENTICADO);
        verifyNoInteractions(reembolsoUseCase);
    }

    @Test
    void tokenIncorrectoResponde401() {
        webTestClient.post().uri("/reembolsos").header(HttpHeaders.AUTHORIZATION, "Bearer otro-token")
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange()
                .expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.status").isEqualTo(401);
        verifyNoInteractions(reembolsoUseCase);
    }

    @Test
    void esquemaDistintoDeBearerResponde401() {
        webTestClient.get().uri("/reembolsos/RB-0001").header(HttpHeaders.AUTHORIZATION, "Basic dG9rZW4=")
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void tokenValidoPermiteCrear() {
        when(reembolsoUseCase.crearReembolso(any(), any())).thenReturn(Mono.just(new Reembolso()));
        webTestClient.post().uri("/reembolsos").header(HttpHeaders.AUTHORIZATION, BEARER_VALIDO)
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange()
                .expectStatus().isCreated();
    }

    @Test
    void tokenValidoPermiteConsultarReembolsoYAcumulados() {
        when(reembolsoUseCase.consultarReembolso(anyString())).thenReturn(Mono.just(new Reembolso()));
        when(acumuladoUseCase.consultarAcumulados(anyString(), any())).thenReturn(Mono.just(new ResumenAcumulado()));

        webTestClient.get().uri("/reembolsos/RB-0001").header(HttpHeaders.AUTHORIZATION, BEARER_VALIDO)
                .exchange().expectStatus().isOk();
        webTestClient.get().uri("/asegurados/ASE-01/acumulados").header(HttpHeaders.AUTHORIZATION, BEARER_VALIDO)
                .exchange().expectStatus().isOk();
    }

    @Test
    void rutaNoDeclaradaSeNiegaAunConTokenValido() {
        webTestClient.delete().uri("/reembolsos/RB-0001").header(HttpHeaders.AUTHORIZATION, BEARER_VALIDO)
                .exchange().expectStatus().isForbidden()
                .expectBody().jsonPath("$.message").isEqualTo(SecurityErrorHandler.MENSAJE_SIN_PERMISOS);
        verifyNoInteractions(reembolsoUseCase);
    }
}
