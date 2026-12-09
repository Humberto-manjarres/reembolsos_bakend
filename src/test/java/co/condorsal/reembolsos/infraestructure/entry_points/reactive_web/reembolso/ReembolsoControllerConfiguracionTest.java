package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.reembolso;

import co.condorsal.reembolsos.application.TransformerConfig;
import co.condorsal.reembolsos.domain.model.reembolso.Reembolso;
import co.condorsal.reembolsos.domain.usecase.acumulado.AcumuladoUseCase;
import co.condorsal.reembolsos.domain.usecase.reembolso.ReembolsoUseCase;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.acumulado.AcumuladoController;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.security.SecurityConfig;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.security.SecurityErrorHandler;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.security.TokenServicioAuthenticationConverter;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.security.TokenServicioAuthenticationManager;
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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Verifica con la configuración real de application.yml (Jackson de Spring Boot) lo que bindToController no carga:
 * Jackson 3 trunca decimales a entero por defecto; accept-float-as-int=false lo convierte en 400.
 */
@WebFluxTest(controllers = {ReembolsoController.class, AcumuladoController.class},
        properties = "app.seguridad.token-servicio=token-de-prueba")
@Import({SecurityConfig.class, TokenServicioAuthenticationConverter.class, TokenServicioAuthenticationManager.class,
        SecurityErrorHandler.class, TransformerConfig.class})
class ReembolsoControllerConfiguracionTest {

    private static final String CUERPO = """
            {"aseguradoId":"ASE-03","fechaAtencion":"2026-11-10","tipoGasto":"CONSULTA","numeroFactura":"FE-1",
             "nitEmisor":"900123456","valorFactura":%s,"diagnosticoCie10":"F321"}""";

    @Autowired private WebTestClient webTestClient;
    @MockitoBean private ReembolsoUseCase reembolsoUseCase;
    @MockitoBean private AcumuladoUseCase acumuladoUseCase;

    private WebTestClient.ResponseSpec post(String valorFactura) {
        return webTestClient.post().uri("/reembolsos")
                .header(HttpHeaders.AUTHORIZATION, "Bearer token-de-prueba")
                .header("Idempotency-Key", "3f1c2a4e-8b7d-4c21-9e5f-0a1b2c3d4e5f")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(CUERPO.formatted(valorFactura))
                .exchange();
    }

    @Test
    void valorFacturaDecimalResponde400() {
        post("1500.5").expectStatus().isBadRequest()
                .expectBody().jsonPath("$.status").isEqualTo(400);
        verifyNoInteractions(reembolsoUseCase);
    }

    @Test
    void valorFacturaEnteroSeAcepta() {
        when(reembolsoUseCase.crearReembolso(any(), any())).thenReturn(Mono.just(new Reembolso()));
        post("1500").expectStatus().isCreated();
    }
}
