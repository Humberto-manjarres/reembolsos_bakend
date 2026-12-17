package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_web.pago;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Orden del SPT: respuesta del POST (201/409) y cada elemento de la lista del GET. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SptOrdenPagoResponse(String ordenId, String estado) {
}
