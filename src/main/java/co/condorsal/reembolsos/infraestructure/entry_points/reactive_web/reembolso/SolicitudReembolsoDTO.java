package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.reembolso;

import co.condorsal.reembolsos.domain.model.reembolso.TipoGasto;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.time.LocalDate;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class SolicitudReembolsoDTO {
    private String aseguradoId;
    private LocalDate fechaAtencion;
    private TipoGasto tipoGasto;
    private String numeroFactura;
    private String nitEmisor;
    private Long valorFactura;
    @ToString.Exclude
    private String diagnosticoCie10;
}
