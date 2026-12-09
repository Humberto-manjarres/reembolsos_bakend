package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.reembolso;

import co.condorsal.reembolsos.domain.model.exception.CampoObligatorioException;
import co.condorsal.reembolsos.domain.model.exception.ClaveIdempotenciaReutilizadaException;
import co.condorsal.reembolsos.domain.model.exception.RecursoDuplicadoException;
import co.condorsal.reembolsos.domain.model.exception.RecursoNoEncontradoException;
import co.condorsal.reembolsos.domain.model.reembolso.EstadoPago;
import co.condorsal.reembolsos.domain.model.reembolso.EstadoReembolso;
import co.condorsal.reembolsos.domain.model.reembolso.Reembolso;
import co.condorsal.reembolsos.domain.model.reembolso.TipoGasto;
import co.condorsal.reembolsos.domain.usecase.reembolso.ReembolsoUseCase;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class ReembolsoControllerTest {

    private static final String CLAVE = "3f1c2a4e-8b7d-4c21-9e5f-0a1b2c3d4e5f";
    private static final String CUERPO = """
            {"aseguradoId":"ASE-03","fechaAtencion":"2026-11-10","tipoGasto":"CONSULTA","numeroFactura":"FE-1",
             "nitEmisor":"900123456","valorFactura":200000,"diagnosticoCie10":"F321"}""";

    @Mock private ReembolsoUseCase useCase;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        ReembolsoController controller = new ReembolsoController(Mappers.getMapper(ReembolsoTransformer.class), useCase);
        client = WebTestClient.bindToController(controller).controllerAdvice(new GlobalExceptionHandler()).build();
    }

    private WebTestClient.ResponseSpec post(String cuerpo) {
        return client.post().uri("/reembolsos").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", CLAVE).bodyValue(cuerpo).exchange();
    }

    @Test
    void crearResponde201SoloConLosCamposDelContrato() {
        Reembolso aprobado = Reembolso.builder().id("RB-0009").estado(EstadoReembolso.APROBADO)
                .valorDeducible(50_000L).valorReembolsado(120_000L).estadoPago(EstadoPago.PENDIENTE)
                .diagnosticoCie10("F321").aseguradoId("ASE-03").build();
        when(useCase.crearReembolso(any(), eq(CLAVE))).thenReturn(Mono.just(aprobado));

        post(CUERPO).expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.id").isEqualTo("RB-0009")
                .jsonPath("$.estado").isEqualTo("APROBADO")
                .jsonPath("$.valorDeducible").isEqualTo(50_000)
                .jsonPath("$.valorReembolsado").isEqualTo(120_000)
                .jsonPath("$.estadoPago").isEqualTo("PENDIENTE")
                .jsonPath("$.diagnosticoCie10").doesNotExist()
                .jsonPath("$.aseguradoId").doesNotExist();
    }

    @Test
    void crearPasaAlCasoDeUsoTodosLosCamposYLaClave() {
        when(useCase.crearReembolso(any(), anyString())).thenReturn(Mono.just(new Reembolso()));

        post(CUERPO).expectStatus().isCreated();

        ArgumentCaptor<Reembolso> captor = ArgumentCaptor.forClass(Reembolso.class);
        verify(useCase).crearReembolso(captor.capture(), eq(CLAVE));
        Reembolso enviado = captor.getValue();
        assertThat(enviado.getAseguradoId()).isEqualTo("ASE-03");
        assertThat(enviado.getFechaAtencion()).isEqualTo(LocalDate.parse("2026-11-10"));
        assertThat(enviado.getTipoGasto()).isEqualTo(TipoGasto.CONSULTA);
        assertThat(enviado.getValorFactura()).isEqualTo(200_000L);
        assertThat(enviado.getDiagnosticoCie10()).isEqualTo("F321");
        assertThat(enviado.getId()).isNull();
    }

    @Test
    void jsonInvalidoResponde400SinRegistrarElCuerpo(CapturedOutput salida) {
        post("{\"aseguradoId\":\"ASE-03\",\"numeroDocumento\":\"1045903112\",").expectStatus().isBadRequest()
                .expectBody().jsonPath("$.status").isEqualTo(400).jsonPath("$.path").isEqualTo("/reembolsos");
        verifyNoInteractions(useCase);
        assertThat(salida.getAll()).doesNotContain("1045903112");
    }

    @Test
    void tipoGastoInvalidoResponde400() {
        post(CUERPO.replace("CONSULTA", "SPA")).expectStatus().isBadRequest();
        verifyNoInteractions(useCase);
    }

    @Test
    void obligatoriosFaltantesResponde400ConLaListaDeCampos() {
        when(useCase.crearReembolso(any(), any()))
                .thenReturn(Mono.error(new CampoObligatorioException("Reembolso", List.of("aseguradoId", "Idempotency-Key"))));

        client.post().uri("/reembolsos").contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange()
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.message")
                .isEqualTo("Reembolso: los siguientes campos son obligatorios: aseguradoId, Idempotency-Key");
    }

    @Test
    void aseguradoInexistenteResponde404() {
        when(useCase.crearReembolso(any(), any()))
                .thenReturn(Mono.error(new RecursoNoEncontradoException("Asegurado", "ASE-99")));
        post(CUERPO).expectStatus().isNotFound()
                .expectBody().jsonPath("$.error").isEqualTo("Not Found");
    }

    @Test
    void facturaDuplicadaResponde409() {
        when(useCase.crearReembolso(any(), any()))
                .thenReturn(Mono.error(new RecursoDuplicadoException("Factura", "900123456/FE-1")));
        post(CUERPO).expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.message").isEqualTo("Factura ya reembolsada con identificador: 900123456/FE-1");
    }

    @Test
    void claveReutilizadaResponde422() {
        when(useCase.crearReembolso(any(), any())).thenReturn(Mono.error(new ClaveIdempotenciaReutilizadaException()));
        post(CUERPO).expectStatus().isEqualTo(422)
                .expectBody().jsonPath("$.status").isEqualTo(422);
    }

    @Test
    void errorInesperadoResponde500SinDetalleTecnico() {
        when(useCase.crearReembolso(any(), any())).thenReturn(Mono.error(new IllegalStateException("detalle SQL interno")));
        post(CUERPO).expectStatus().is5xxServerError()
                .expectBody().jsonPath("$.message").isEqualTo("Ocurrió un error interno en el servidor");
    }

    @Test
    void consultarResponde200SinDiagnostico() {
        Reembolso rb = Reembolso.builder().id("RB-0001").aseguradoId("ASE-01").estado(EstadoReembolso.APROBADO)
                .estadoPago(EstadoPago.ENVIADA).diagnosticoCie10("F321").valorFactura(320_000L).build();
        when(useCase.consultarReembolso("RB-0001")).thenReturn(Mono.just(rb));

        client.get().uri("/reembolsos/RB-0001").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo("RB-0001")
                .jsonPath("$.estadoPago").isEqualTo("ENVIADA")
                .jsonPath("$.valorFactura").isEqualTo(320_000)
                .jsonPath("$.diagnosticoCie10").doesNotExist();
    }

    @Test
    void consultarInexistenteResponde404() {
        when(useCase.consultarReembolso("RB-9999"))
                .thenReturn(Mono.error(new RecursoNoEncontradoException("Reembolso", "RB-9999")));
        client.get().uri("/reembolsos/RB-9999").exchange().expectStatus().isNotFound();
    }
}
