package co.condorsal.reembolsos.domain.model.pago.gateway;

import co.condorsal.reembolsos.domain.model.pago.PagoPendiente;
import reactor.core.publisher.Mono;

public interface PagoPendienteGateway {
    Mono<Void> registrarPagoPendiente(PagoPendiente pago);
}
