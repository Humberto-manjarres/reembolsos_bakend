package co.condorsal.reembolsos.domain.model.pago;

/** Orden de pago por enviar al SPT (fila del outbox). Sin datos bancarios: se leen al enviar. */
public record PagoPendiente(String reembolsoId, String aseguradoId, String referenciaCliente, long valor, String concepto) {
}
