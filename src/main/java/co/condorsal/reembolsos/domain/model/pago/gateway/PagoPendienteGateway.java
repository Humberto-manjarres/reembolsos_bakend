package co.condorsal.reembolsos.domain.model.pago.gateway;

import co.condorsal.reembolsos.domain.model.pago.EstadoEnvio;
import co.condorsal.reembolsos.domain.model.pago.PagoPendiente;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;

/** Outbox de órdenes de pago al SPT. */
public interface PagoPendienteGateway {

    Mono<Void> registrarPagoPendiente(PagoPendiente pago);

    /** true si esta instancia ganó el cupo global de llamadas del segundo actual (atómico entre instancias). */
    Mono<Boolean> reservarCupoEnvio();

    /** Toma hasta {@code cupo} filas vencidas sin bloquear a otras instancias y las aparta durante {@code lease}. */
    Flux<PagoPendiente> reclamarPendientes(int cupo, Duration lease);

    Mono<Void> marcarEnviada(PagoPendiente pago, String ordenId);

    Mono<Void> reprogramar(PagoPendiente pago, EstadoEnvio estado, Instant proximoIntento, int intentos, String error);

    Mono<Void> marcarFallida(PagoPendiente pago, int intentos, String error);
}
