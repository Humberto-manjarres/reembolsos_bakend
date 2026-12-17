package co.condorsal.reembolsos.domain.model.pago;

import co.condorsal.reembolsos.domain.model.asegurado.DatosPago;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrdenPagoTest {

    @Test
    void toStringNoIncluyeDocumentoNiCuenta() {
        DatosPago datos = DatosPago.builder().tipoDocumento("CC").numeroDocumento("1012345678").banco("007")
                .tipoCuenta("AHORROS").numeroCuenta("987654321").build();

        String texto = new OrdenPago("RB0009", datos, 160_000, "Reembolso RB0009").toString();

        assertThat(texto).contains("RB0009").doesNotContain("1012345678").doesNotContain("987654321");
    }
}
