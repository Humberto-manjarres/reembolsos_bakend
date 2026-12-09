package co.condorsal.reembolsos.domain.model.acumulado;

import co.condorsal.reembolsos.domain.model.poliza.Poliza;
import co.condorsal.reembolsos.domain.model.poliza.TipoPoliza;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClaveDeducibleTest {

    @Test
    void familiarCargaElDeducibleALaPoliza() {
        Poliza familiar = Poliza.builder().id("POL-101").tipo(TipoPoliza.FAMILIAR).build();
        assertThat(ClaveDeducible.de(familiar, "ASE-03"))
                .isEqualTo(new ClaveDeducible(AmbitoDeducible.POLIZA, "POL-101"));
    }

    @Test
    void colectivaCargaElDeducibleAlAsegurado() {
        Poliza colectiva = Poliza.builder().id("POL-900").tipo(TipoPoliza.COLECTIVA).build();
        assertThat(ClaveDeducible.de(colectiva, "ASE-07"))
                .isEqualTo(new ClaveDeducible(AmbitoDeducible.ASEGURADO, "ASE-07"));
    }
}
