package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.acumulado;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class AcumuladoDTO {
    private String aseguradoId;
    private LocalDate anioPolizaDesde;
    private LocalDate anioPolizaHasta;
    private long deducibleAnual;
    private long deducibleConsumido;
    private long reembolsadoAnio;
    private long topeAnual;
    private long saldoTope;
}
