package co.condorsal.reembolsos.domain.model.pago;

/** Estado de la fila del outbox (pago_pendiente). VERIFICAR: hubo un resultado ambiguo, se consulta antes de reenviar. */
public enum EstadoEnvio {
    PENDIENTE,
    VERIFICAR,
    ENVIADA,
    FALLIDA
}
