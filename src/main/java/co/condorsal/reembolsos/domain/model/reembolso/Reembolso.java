package co.condorsal.reembolsos.domain.model.reembolso;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.time.LocalDate;
import java.util.UUID;

@Data
@Builder(toBuilder = true)
@AllArgsConstructor
@NoArgsConstructor
public class Reembolso {
    private String id;
    private String aseguradoId;
    private LocalDate fechaAtencion;
    private LocalDate fechaSolicitud;
    private TipoGasto tipoGasto;
    private String numeroFactura;
    private String nitEmisor;
    private Long valorFactura;
    @ToString.Exclude
    private String diagnosticoCie10;
    private LocalDate anioPolizaDesde;
    private Long valorDeducible;
    private Long valorReembolsado;
    private EstadoReembolso estado;
    private MotivoRechazo motivoRechazo;
    private EstadoPago estadoPago;
    private String ordenPago;
    private UUID claveIdempotencia;
    private String hashSolicitud;
}
