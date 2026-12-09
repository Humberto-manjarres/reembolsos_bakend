package co.condorsal.reembolsos.domain.usecase.acumulado;

import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoAsegurado;
import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.AmbitoDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.ClaveDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.gateway.AcumuladoGateway;
import co.condorsal.reembolsos.domain.model.asegurado.Asegurado;
import co.condorsal.reembolsos.domain.model.asegurado.EstadoAsegurado;
import co.condorsal.reembolsos.domain.model.asegurado.gateway.AseguradoGateway;
import co.condorsal.reembolsos.domain.model.exception.CampoInvalidoException;
import co.condorsal.reembolsos.domain.model.exception.RecursoNoEncontradoException;
import co.condorsal.reembolsos.domain.model.poliza.Poliza;
import co.condorsal.reembolsos.domain.model.poliza.TipoPoliza;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AcumuladoUseCaseTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final Poliza POL_101 = new Poliza("POL-101", TipoPoliza.FAMILIAR,
            LocalDate.parse("2024-08-01"), LocalDate.parse("2027-07-31"), 80, 400_000, 20_000_000);
    private static final Poliza POL_102 = new Poliza("POL-102", TipoPoliza.FAMILIAR,
            LocalDate.parse("2025-02-15"), LocalDate.parse("2027-02-14"), 70, 600_000, 12_000_000);
    private static final Poliza POL_900 = new Poliza("POL-900", TipoPoliza.COLECTIVA,
            LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31"), 90, 250_000, 8_000_000);

    @Mock private AseguradoGateway aseguradoGateway;
    @Mock private AcumuladoGateway acumuladoGateway;

    private AcumuladoUseCase useCase() {
        Clock clock = Clock.fixed(LocalDate.parse("2026-11-20").atTime(10, 0).atZone(BOGOTA).toInstant(), BOGOTA);
        return new AcumuladoUseCase(aseguradoGateway, acumuladoGateway, clock);
    }

    private void asegurado(String id, Poliza poliza) {
        when(aseguradoGateway.consultarAsegurado(id))
                .thenReturn(Mono.just(new Asegurado(id, EstadoAsegurado.ACTIVO, poliza)));
    }

    @Test
    void familiarMuestraElDeducibleDeLaPolizaYElTopeDelAsegurado() {
        asegurado("ASE-03", POL_101);
        LocalDate anio = LocalDate.parse("2026-08-01");
        ClaveDeducible clave = new ClaveDeducible(AmbitoDeducible.POLIZA, "POL-101");
        when(acumuladoGateway.consultarDeducible(clave, anio))
                .thenReturn(Mono.just(new AcumuladoDeducible(clave, anio, 350_000)));
        when(acumuladoGateway.consultarAcumuladoAsegurado("ASE-03", anio)).thenReturn(Mono.empty());

        StepVerifier.create(useCase().consultarAcumulados("ASE-03", LocalDate.parse("2026-11-20")))
                .assertNext(r -> {
                    assertThat(r.getAseguradoId()).isEqualTo("ASE-03");
                    assertThat(r.getAnioPolizaDesde()).isEqualTo(anio);
                    assertThat(r.getAnioPolizaHasta()).isEqualTo(LocalDate.parse("2027-07-31"));
                    assertThat(r.getDeducibleAnual()).isEqualTo(400_000);
                    assertThat(r.getDeducibleConsumido()).isEqualTo(350_000);
                    assertThat(r.getReembolsadoAnio()).isZero();
                    assertThat(r.getTopeAnual()).isEqualTo(20_000_000);
                    assertThat(r.getSaldoTope()).isEqualTo(20_000_000);
                })
                .verifyComplete();
    }

    @Test
    void saldoDelTopeDeASE04TrasRB0005() {
        asegurado("ASE-04", POL_102);
        LocalDate anio = LocalDate.parse("2026-02-15");
        ClaveDeducible clave = new ClaveDeducible(AmbitoDeducible.POLIZA, "POL-102");
        when(acumuladoGateway.consultarDeducible(clave, anio))
                .thenReturn(Mono.just(new AcumuladoDeducible(clave, anio, 600_000)));
        when(acumuladoGateway.consultarAcumuladoAsegurado("ASE-04", anio))
                .thenReturn(Mono.just(new AcumuladoAsegurado("ASE-04", anio, 11_900_000)));

        StepVerifier.create(useCase().consultarAcumulados("ASE-04", LocalDate.parse("2026-03-20")))
                .assertNext(r -> assertThat(r.getSaldoTope()).isEqualTo(100_000))
                .verifyComplete();
    }

    @Test
    void colectivaUsaElDeducibleDelAseguradoYSinFilasDaCeros() {
        asegurado("ASE-08", POL_900);
        LocalDate anio = LocalDate.parse("2026-01-01");
        when(acumuladoGateway.consultarDeducible(new ClaveDeducible(AmbitoDeducible.ASEGURADO, "ASE-08"), anio))
                .thenReturn(Mono.empty());
        when(acumuladoGateway.consultarAcumuladoAsegurado("ASE-08", anio)).thenReturn(Mono.empty());

        StepVerifier.create(useCase().consultarAcumulados("ASE-08", null))
                .assertNext(r -> {
                    assertThat(r.getAnioPolizaDesde()).isEqualTo(anio);
                    assertThat(r.getDeducibleConsumido()).isZero();
                    assertThat(r.getReembolsadoAnio()).isZero();
                    assertThat(r.getSaldoTope()).isEqualTo(8_000_000);
                })
                .verifyComplete();
    }

    @Test
    void fechaFueraDeVigenciaResponde400() {
        asegurado("ASE-07", POL_900);

        StepVerifier.create(useCase().consultarAcumulados("ASE-07", LocalDate.parse("2027-01-15")))
                .expectError(CampoInvalidoException.class)
                .verify();
        verifyNoInteractions(acumuladoGateway);
    }

    @Test
    void aseguradoInexistenteResponde404() {
        when(aseguradoGateway.consultarAsegurado("ASE-99")).thenReturn(Mono.empty());

        StepVerifier.create(useCase().consultarAcumulados("ASE-99", null))
                .expectError(RecursoNoEncontradoException.class)
                .verify();
        verifyNoInteractions(acumuladoGateway);
    }
}
