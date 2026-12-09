package co.condorsal.reembolsos.domain.model.poliza;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class Poliza {
    private String id;
    private TipoPoliza tipo;
    private LocalDate inicioVigencia;
    private LocalDate finVigencia;
    private int porcentajeReembolso;
    private long deducibleAnual;
    private long topeAnualAsegurado;

    /** Vigencia con ambos extremos incluidos. */
    public boolean cubre(LocalDate fecha) {
        return !fecha.isBefore(inicioVigencia) && !fecha.isAfter(finVigencia);
    }

    /** Solo es válido para fechas cubiertas por la póliza. */
    public AnioPoliza anioPolizaDe(LocalDate fecha) {
        long aniosCompletos = ChronoUnit.YEARS.between(inicioVigencia, fecha);
        LocalDate desde = inicioVigencia.plusYears(aniosCompletos);
        LocalDate finAnio = desde.plusYears(1).minusDays(1);
        LocalDate hasta = finAnio.isAfter(finVigencia) ? finVigencia : finAnio;
        return new AnioPoliza(desde, hasta);
    }
}
