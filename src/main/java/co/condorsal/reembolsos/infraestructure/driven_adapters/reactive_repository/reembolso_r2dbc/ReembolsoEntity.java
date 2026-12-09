package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.reembolso_r2dbc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.LocalDate;
import java.util.UUID;

/** Columnas en snake_case por la estrategia de nombres por defecto. creado_en lo asigna la BD. */
@Getter
@Setter
@ToString
@Builder(toBuilder = true)
@AllArgsConstructor
@NoArgsConstructor
@Table("reembolso")
public class ReembolsoEntity {
    @Id
    private String id;
    private String aseguradoId;
    private LocalDate fechaAtencion;
    private LocalDate fechaSolicitud;
    private String tipoGasto;
    private String numeroFactura;
    private String nitEmisor;
    private Long valorFactura;
    @ToString.Exclude
    private String diagnosticoCie10;
    private LocalDate anioPolizaDesde;
    private Long valorDeducible;
    private Long valorReembolsado;
    private String estado;
    private String motivoRechazo;
    private String estadoPago;
    private String ordenPago;
    private UUID claveIdempotencia;
    private String hashSolicitud;
}
