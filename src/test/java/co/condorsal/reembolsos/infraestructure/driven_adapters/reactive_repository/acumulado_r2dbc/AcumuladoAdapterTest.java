package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.acumulado_r2dbc;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;

/** El SQL de bloqueo se verifica contra Postgres real (pendiente: Testcontainers, P2); aquí, la guarda y el texto. */
class AcumuladoAdapterTest {

    @Test
    void unaFilaActualizadaCompleta() {
        StepVerifier.create(AcumuladoAdapter.verificarActualizacion(1L, "acumulado_deducible")).verifyComplete();
    }

    @Test
    void ceroFilasAbortaLaTransaccion() {
        StepVerifier.create(AcumuladoAdapter.verificarActualizacion(0L, "acumulado_asegurado"))
                .expectError(IllegalStateException.class)
                .verify();
    }

    @Test
    void lasLecturasDeBloqueoUsanForUpdateYLasDeConsultaNo() {
        assertThat(AcumuladoAdapter.SQL_BLOQUEAR_DEDUCIBLE).endsWith("FOR UPDATE");
        assertThat(AcumuladoAdapter.SQL_BLOQUEAR_ASEGURADO).endsWith("FOR UPDATE");
        assertThat(AcumuladoAdapter.SQL_LEER_DEDUCIBLE).doesNotContain("FOR UPDATE");
        assertThat(AcumuladoAdapter.SQL_LEER_ASEGURADO).doesNotContain("FOR UPDATE");
        assertThat(AcumuladoAdapter.SQL_CREAR_DEDUCIBLE).contains("ON CONFLICT DO NOTHING");
        assertThat(AcumuladoAdapter.SQL_CREAR_ASEGURADO).contains("ON CONFLICT DO NOTHING");
    }
}
