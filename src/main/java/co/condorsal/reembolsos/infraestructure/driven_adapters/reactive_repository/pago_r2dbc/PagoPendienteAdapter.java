package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.pago_r2dbc;

import co.condorsal.reembolsos.domain.model.pago.PagoPendiente;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoPendienteGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

/** Outbox hacia el SPT. Parte 1: solo el registro (en la misma transacción que el reembolso). */
@Repository
@RequiredArgsConstructor
public class PagoPendienteAdapter implements PagoPendienteGateway {

    static final String SQL_REGISTRAR = """
            INSERT INTO pago_pendiente (reembolso_id, asegurado_id, referencia_cliente, valor, concepto, estado)
            VALUES (:reembolsoId, :aseguradoId, :referenciaCliente, :valor, :concepto, 'PENDIENTE')""";

    private final DatabaseClient databaseClient;

    @Override
    public Mono<Void> registrarPagoPendiente(PagoPendiente pago) {
        return databaseClient.sql(SQL_REGISTRAR)
                .bind("reembolsoId", pago.reembolsoId())
                .bind("aseguradoId", pago.aseguradoId())
                .bind("referenciaCliente", pago.referenciaCliente())
                .bind("valor", pago.valor())
                .bind("concepto", pago.concepto())
                .fetch().rowsUpdated()
                .then();
    }
}
