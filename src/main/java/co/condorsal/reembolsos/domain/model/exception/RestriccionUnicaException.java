package co.condorsal.reembolsos.domain.model.exception;

/** Violación de un índice único al persistir. Sin código HTTP: la interpreta el caso de uso. */
public class RestriccionUnicaException extends RuntimeException {
    public RestriccionUnicaException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
