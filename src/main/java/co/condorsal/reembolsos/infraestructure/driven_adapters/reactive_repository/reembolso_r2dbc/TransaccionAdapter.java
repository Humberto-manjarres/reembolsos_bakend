package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.reembolso_r2dbc;

import co.condorsal.reembolsos.domain.model.reembolso.gateway.TransaccionGateway;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.function.Supplier;

/** Transacción reactiva (READ COMMITTED): los SELECT ... FOR UPDATE se mantienen hasta el commit o rollback. */
@Component
public class TransaccionAdapter implements TransaccionGateway {

    private final TransactionalOperator transactionalOperator;

    public TransaccionAdapter(ReactiveTransactionManager transactionManager) {
        this.transactionalOperator = TransactionalOperator.create(transactionManager);
    }

    @Override
    public <T> Mono<T> enTransaccion(Supplier<Mono<T>> operacion) {
        return transactionalOperator.transactional(Mono.defer(operacion));
    }
}
