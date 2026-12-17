package co.condorsal.reembolsos.domain.model.pago;

/** Orden de pago por enviar al SPT (fila del outbox). Sin datos bancarios: se leen al enviar. */
public record PagoPendiente(Long id, String reembolsoId, String aseguradoId, String referenciaCliente, long valor,
                            String concepto, EstadoEnvio estado, int intentos) {

    /** Fila nueva: aún sin id, PENDIENTE y sin intentos. */
    public PagoPendiente(String reembolsoId, String aseguradoId, String referenciaCliente, long valor, String concepto) {
        this(null, reembolsoId, aseguradoId, referenciaCliente, valor, concepto, EstadoEnvio.PENDIENTE, 0);
    }
}
