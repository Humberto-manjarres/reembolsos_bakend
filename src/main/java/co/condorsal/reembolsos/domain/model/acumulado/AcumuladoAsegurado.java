package co.condorsal.reembolsos.domain.model.acumulado;

import java.time.LocalDate;

public record AcumuladoAsegurado(String aseguradoId, LocalDate anioPolizaDesde, long reembolsado) {
}
