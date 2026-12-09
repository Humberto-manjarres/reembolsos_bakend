package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.reembolso;

import co.condorsal.reembolsos.domain.model.reembolso.EstadoPago;
import co.condorsal.reembolsos.domain.model.reembolso.EstadoReembolso;
import co.condorsal.reembolsos.domain.model.reembolso.MotivoRechazo;
import co.condorsal.reembolsos.domain.model.reembolso.TipoGasto;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/** Respuesta del GET. Sin diagnóstico (S-16) ni datos de idempotencia. */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ReembolsoDTO {
    private String id;
    private String aseguradoId;
    private LocalDate fechaAtencion;
    private LocalDate fechaSolicitud;
    private TipoGasto tipoGasto;
    private String numeroFactura;
    private String nitEmisor;
    private Long valorFactura;
    private Long valorDeducible;
    private Long valorReembolsado;
    private EstadoReembolso estado;
    private MotivoRechazo motivoRechazo;
    private EstadoPago estadoPago;
    private String ordenPago;
}
