package co.condorsal.reembolsos.domain.model.reembolso.gateway;

import co.condorsal.reembolsos.domain.model.reembolso.Reembolso;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface ReembolsoGateway {
    /** Siguiente identificador RB-%04d. */
    Mono<String> siguienteId();

    /** Inserta (nunca actualiza). Una violación de índice único sale como RestriccionUnicaException. */
    Mono<Reembolso> registrarReembolso(Reembolso reembolso);

    Mono<Reembolso> consultarReembolso(String id);

    Mono<Reembolso> consultarPorClaveIdempotencia(UUID claveIdempotencia);

    /** El SPT confirmó la orden: estado_pago = ENVIADA y orden_pago = ordenId. */
    Mono<Void> registrarOrdenPago(String reembolsoId, String ordenId);
}
