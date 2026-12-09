package co.condorsal.reembolsos.domain.model.reembolso.gateway;

import reactor.core.publisher.Mono;

import java.util.function.Supplier;

/** Unidad de trabajo: todo lo que corre dentro de la operación se confirma o se deshace junto. */
public interface TransaccionGateway {
    <T> Mono<T> enTransaccion(Supplier<Mono<T>> operacion);
}
