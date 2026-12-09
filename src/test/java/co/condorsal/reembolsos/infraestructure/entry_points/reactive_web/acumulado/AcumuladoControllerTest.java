package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.acumulado;

import co.condorsal.reembolsos.domain.model.acumulado.ResumenAcumulado;
import co.condorsal.reembolsos.domain.model.exception.CampoInvalidoException;
import co.condorsal.reembolsos.domain.model.exception.RecursoNoEncontradoException;
import co.condorsal.reembolsos.domain.usecase.acumulado.AcumuladoUseCase;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.Map;

import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AcumuladoControllerTest {

    @Mock private AcumuladoUseCase useCase;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        AcumuladoController controller = new AcumuladoController(Mappers.getMapper(AcumuladoTransformer.class), useCase);
        client = WebTestClient.bindToController(controller).controllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void respondeLosOchoCamposDelContrato() {
        ResumenAcumulado resumen = new ResumenAcumulado("ASE-04", LocalDate.parse("2026-02-15"),
                LocalDate.parse("2027-02-14"), 600_000, 600_000, 11_900_000, 12_000_000, 100_000);
        when(useCase.consultarAcumulados("ASE-04", LocalDate.parse("2026-03-20"))).thenReturn(Mono.just(resumen));

        client.get().uri("/asegurados/ASE-04/acumulados?fecha=2026-03-20").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.aseguradoId").isEqualTo("ASE-04")
                .jsonPath("$.anioPolizaDesde").isEqualTo("2026-02-15")
                .jsonPath("$.anioPolizaHasta").isEqualTo("2027-02-14")
                .jsonPath("$.deducibleAnual").isEqualTo(600_000)
                .jsonPath("$.deducibleConsumido").isEqualTo(600_000)
                .jsonPath("$.reembolsadoAnio").isEqualTo(11_900_000)
                .jsonPath("$.topeAnual").isEqualTo(12_000_000)
                .jsonPath("$.saldoTope").isEqualTo(100_000);
    }

    @Test
    void sinFechaPasaNullAlCasoDeUso() {
        when(useCase.consultarAcumulados("ASE-04", null)).thenReturn(Mono.just(new ResumenAcumulado()));
        client.get().uri("/asegurados/ASE-04/acumulados").exchange().expectStatus().isOk();
    }

    @Test
    void fechaMalFormadaResponde400() {
        client.get().uri("/asegurados/ASE-04/acumulados?fecha=20-03-2026").exchange().expectStatus().isBadRequest();
        verifyNoInteractions(useCase);
    }

    @Test
    void fechaFueraDeVigenciaResponde400() {
        when(useCase.consultarAcumulados("ASE-07", LocalDate.parse("2027-01-15")))
                .thenReturn(Mono.error(new CampoInvalidoException("Acumulado", Map.of("fecha", "fuera de la vigencia de la póliza"))));
        client.get().uri("/asegurados/ASE-07/acumulados?fecha=2027-01-15").exchange()
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.message")
                .isEqualTo("Acumulado: campos inválidos: fecha (fuera de la vigencia de la póliza)");
    }

    @Test
    void aseguradoInexistenteResponde404() {
        when(useCase.consultarAcumulados(org.mockito.ArgumentMatchers.eq("ASE-99"), isNull()))
                .thenReturn(Mono.error(new RecursoNoEncontradoException("Asegurado", "ASE-99")));
        client.get().uri("/asegurados/ASE-99/acumulados").exchange().expectStatus().isNotFound();
    }
}
