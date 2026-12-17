package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.reembolso_r2dbc;

import co.condorsal.reembolsos.domain.model.exception.RestriccionUnicaException;
import co.condorsal.reembolsos.domain.model.reembolso.Reembolso;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.ReembolsoGateway;
import io.r2dbc.spi.R2dbcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Slf4j
@Repository
@RequiredArgsConstructor
public class ReembolsoAdapter implements ReembolsoGateway {

    static final String SQL_SIGUIENTE_ID = "SELECT nextval('reembolso_seq') AS siguiente";
    static final String SQL_STATE_VIOLACION_UNICA = "23505";
    static final String SQL_REGISTRAR_ORDEN_PAGO =
            "UPDATE reembolso SET estado_pago = 'ENVIADA', orden_pago = :ordenPago WHERE id = :id";

    private final R2dbcEntityTemplate template;
    private final DatabaseClient databaseClient;
    private final ReembolsoRepository repository;
    private final ReembolsoTransformerRepository mapper;

    @Override
    public Mono<String> siguienteId() {
        return databaseClient.sql(SQL_SIGUIENTE_ID)
                .map(row -> row.get("siguiente", Long.class))
                .one()
                .map(numero -> String.format("RB-%04d", numero));
    }

    /** insert y no save: con id asignado, save haría UPDATE. */
    @Override
    public Mono<Reembolso> registrarReembolso(Reembolso reembolso) {
        return Mono.fromSupplier(() -> mapper.toEntity(reembolso))
                .flatMap(template::insert)
                .onErrorMap(ReembolsoAdapter::esViolacionUnica, error -> {
                    log.warn("Violación de índice único al registrar el reembolso {}", reembolso.getId());
                    return new RestriccionUnicaException("Violación de índice único en reembolso", error);
                })
                .map(mapper::toDomain);
    }

    @Override
    public Mono<Reembolso> consultarReembolso(String id) {
        return repository.findById(id).map(mapper::toDomain);
    }

    @Override
    public Mono<Reembolso> consultarPorClaveIdempotencia(UUID claveIdempotencia) {
        return repository.findByClaveIdempotencia(claveIdempotencia).map(mapper::toDomain);
    }

    @Override
    public Mono<Void> registrarOrdenPago(String reembolsoId, String ordenId) {
        return databaseClient.sql(SQL_REGISTRAR_ORDEN_PAGO)
                .bind("ordenPago", ordenId)
                .bind("id", reembolsoId)
                .fetch().rowsUpdated()
                .then();
    }

    /** Solo índices únicos (23505); FK o CHECK violados siguen como error inesperado. */
    static boolean esViolacionUnica(Throwable error) {
        if (error instanceof DuplicateKeyException) {
            return true;
        }
        for (Throwable actual = error; actual != null; actual = actual.getCause()) {
            if (actual instanceof R2dbcException r2dbc && SQL_STATE_VIOLACION_UNICA.equals(r2dbc.getSqlState())) {
                return true;
            }
        }
        return false;
    }
}
