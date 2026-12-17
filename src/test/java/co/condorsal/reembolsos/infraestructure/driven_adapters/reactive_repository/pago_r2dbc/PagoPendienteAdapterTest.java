package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.pago_r2dbc;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** El SQL se verifica contra Postgres real (pendiente: Testcontainers, P2); aquí, el texto y las guardas. */
class PagoPendienteAdapterTest {

    @Test
    void elReclamoNoBloqueaAOtrasInstanciasYApartaLasFilas() {
        assertThat(PagoPendienteAdapter.SQL_RECLAMAR)
                .contains("FOR UPDATE SKIP LOCKED")
                .contains("estado IN ('PENDIENTE', 'VERIFICAR') AND proximo_intento_en <= now()")
                .contains("LIMIT :cupo")
                .contains("SET proximo_intento_en = now() +");
    }

    @Test
    void elCupoEsUnaSolaSentenciaPorSegundo() {
        assertThat(PagoPendienteAdapter.SQL_RESERVAR_CUPO)
                .startsWith("UPDATE control_envio_spt")
                .contains("ventana_desde <= now() - INTERVAL '1 second'");
    }

    @Test
    void lasTransicionesNoRetrocedenUnaFilaYaConfirmada() {
        assertThat(PagoPendienteAdapter.SQL_MARCAR_ENVIADA).endsWith("estado IN ('PENDIENTE', 'VERIFICAR')");
        assertThat(PagoPendienteAdapter.SQL_REPROGRAMAR).endsWith("estado IN ('PENDIENTE', 'VERIFICAR')");
        assertThat(PagoPendienteAdapter.SQL_MARCAR_FALLIDA).endsWith("estado IN ('PENDIENTE', 'VERIFICAR')");
    }

    @Test
    void elErrorSeRecortaAlTamanoDeLaColumna() {
        assertThat(PagoPendienteAdapter.recortar("x".repeat(300))).hasSize(PagoPendienteAdapter.MAX_ERROR);
        assertThat(PagoPendienteAdapter.recortar("HTTP 503")).isEqualTo("HTTP 503");
    }
}
