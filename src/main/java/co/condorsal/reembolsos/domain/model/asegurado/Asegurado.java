package co.condorsal.reembolsos.domain.model.asegurado;

import co.condorsal.reembolsos.domain.model.poliza.Poliza;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Datos del asegurado que necesita la decisión; sin documento ni cuenta (minimización). */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class Asegurado {
    private String id;
    private EstadoAsegurado estado;
    private Poliza poliza;

    public boolean estaActivo() {
        return estado == EstadoAsegurado.ACTIVO;
    }
}
