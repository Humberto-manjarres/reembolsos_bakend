package co.condorsal.reembolsos.domain.model.asegurado.gateway;

import co.condorsal.reembolsos.domain.model.asegurado.Asegurado;
import co.condorsal.reembolsos.domain.model.asegurado.DatosPago;
import reactor.core.publisher.Mono;

public interface AseguradoGateway {
    /** Asegurado con su póliza; vacío si no existe. */
    Mono<Asegurado> consultarAsegurado(String aseguradoId);

    /** Datos bancarios para la orden de pago; solo los usa el envío al SPT. Vacío si no existe. */
    Mono<DatosPago> consultarDatosPago(String aseguradoId);
}
