package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.reembolso;

import co.condorsal.reembolsos.domain.model.reembolso.EstadoPago;
import co.condorsal.reembolsos.domain.model.reembolso.EstadoReembolso;
import co.condorsal.reembolsos.domain.model.reembolso.MotivoRechazo;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Respuesta del POST: exactamente los campos del contrato. */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ReembolsoCreadoDTO {
    private String id;
    private EstadoReembolso estado;
    private MotivoRechazo motivoRechazo;
    private Long valorDeducible;
    private Long valorReembolsado;
    private EstadoPago estadoPago;
}
