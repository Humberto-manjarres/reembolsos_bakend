package co.condorsal.reembolsos.domain.model.acumulado;

import java.time.LocalDate;

public record AcumuladoDeducible(ClaveDeducible clave, LocalDate anioPolizaDesde, long deducibleConsumido) {
}
