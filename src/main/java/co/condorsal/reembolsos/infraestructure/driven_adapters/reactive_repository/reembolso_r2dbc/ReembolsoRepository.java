package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.reembolso_r2dbc;

import org.springframework.data.r2dbc.repository.R2dbcRepository;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface ReembolsoRepository extends R2dbcRepository<ReembolsoEntity, String> {
    Mono<ReembolsoEntity> findByClaveIdempotencia(UUID claveIdempotencia);
}
