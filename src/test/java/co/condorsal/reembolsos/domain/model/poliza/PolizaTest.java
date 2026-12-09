package co.condorsal.reembolsos.domain.model.poliza;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class PolizaTest {

    private static final Poliza POL_101 = new Poliza("POL-101", TipoPoliza.FAMILIAR,
            LocalDate.parse("2024-08-01"), LocalDate.parse("2027-07-31"), 80, 400_000, 20_000_000);
    private static final Poliza POL_102 = new Poliza("POL-102", TipoPoliza.FAMILIAR,
            LocalDate.parse("2025-02-15"), LocalDate.parse("2027-02-14"), 70, 600_000, 12_000_000);
    private static final Poliza POL_103 = new Poliza("POL-103", TipoPoliza.FAMILIAR,
            LocalDate.parse("2023-05-01"), LocalDate.parse("2026-04-30"), 80, 400_000, 20_000_000);
    private static final Poliza POL_900 = new Poliza("POL-900", TipoPoliza.COLECTIVA,
            LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31"), 90, 250_000, 8_000_000);

    @Test
    void elDiaAntesDelAniversarioPerteneceAlAnioAnterior() {
        assertThat(POL_101.anioPolizaDe(LocalDate.parse("2026-07-31")))
                .isEqualTo(new AnioPoliza(LocalDate.parse("2025-08-01"), LocalDate.parse("2026-07-31")));
    }

    @Test
    void elAniversarioAbreUnNuevoAnioPoliza() {
        assertThat(POL_101.anioPolizaDe(LocalDate.parse("2026-08-01")))
                .isEqualTo(new AnioPoliza(LocalDate.parse("2026-08-01"), LocalDate.parse("2027-07-31")));
    }

    @Test
    void anioPolizaNoCoincideConAnioCalendario() {
        assertThat(POL_102.anioPolizaDe(LocalDate.parse("2026-03-03")))
                .isEqualTo(new AnioPoliza(LocalDate.parse("2026-02-15"), LocalDate.parse("2027-02-14")));
    }

    @Test
    void polizaColectivaDeUnAnio() {
        assertThat(POL_900.anioPolizaDe(LocalDate.parse("2026-10-28")))
                .isEqualTo(new AnioPoliza(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31")));
    }

    @Test
    void hastaSeRecortaAlFinDeVigencia() {
        Poliza corta = new Poliza("P", TipoPoliza.FAMILIAR, LocalDate.parse("2025-01-01"), LocalDate.parse("2026-06-30"),
                80, 1, 1);
        assertThat(corta.anioPolizaDe(LocalDate.parse("2026-03-01")))
                .isEqualTo(new AnioPoliza(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-06-30")));
    }

    @Test
    void vigenciaIncluyeAmbosExtremos() {
        assertThat(POL_103.cubre(LocalDate.parse("2023-05-01"))).isTrue();
        assertThat(POL_103.cubre(LocalDate.parse("2026-04-30"))).isTrue();
        assertThat(POL_103.cubre(LocalDate.parse("2023-04-30"))).isFalse();
        assertThat(POL_103.cubre(LocalDate.parse("2026-05-01"))).isFalse();
    }
}
