package co.condorsal.reembolsos.domain.model.asegurado.gateway;

import co.condorsal.reembolsos.domain.model.asegurado.Asegurado;
import reactor.core.publisher.Mono;

public interface AseguradoGateway {
    /** Asegurado con su póliza; vacío si no existe. */
    Mono<Asegurado> consultarAsegurado(String aseguradoId);
}
