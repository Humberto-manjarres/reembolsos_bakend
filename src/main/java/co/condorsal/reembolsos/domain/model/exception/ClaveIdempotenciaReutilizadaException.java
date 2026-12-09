package co.condorsal.reembolsos.domain.model.exception;

public class ClaveIdempotenciaReutilizadaException extends RuntimeException {
    public ClaveIdempotenciaReutilizadaException() {
        super("La Idempotency-Key ya se usó con una solicitud distinta");
    }
}
