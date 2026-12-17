package co.condorsal.reembolsos.domain.model.pago;

/**
 * Respuesta del SPT traducida por el adapter (nunca lanza excepciones al caso de uso).
 * ordenId solo viene en CREADA, DUPLICADA y ENCONTRADA; detalle es técnico y sin datos sensibles.
 */
public record ResultadoEnvio(Tipo tipo, String ordenId, String detalle) {

    public enum Tipo {
        /** POST 201. */
        CREADA,
        /** POST 409: la referencia ya llegó en las últimas 24 h; trae el ordenId original. */
        DUPLICADA,
        /** POST 400: la orden no es válida; reintentar no sirve. */
        RECHAZADA,
        /** 503 con código FUERA_DE_HORARIO: la orden no se creó. */
        FUERA_DE_HORARIO,
        /** Timeout, error de conexión, 5xx, otro 503 u otra respuesta inesperada: la orden pudo quedar creada. */
        AMBIGUO,
        /** 401/403: problema de configuración de la llave de API. */
        NO_AUTORIZADO,
        /** GET con al menos una orden para la referencia. */
        ENCONTRADA,
        /** GET sin órdenes para la referencia. */
        NO_ENCONTRADA
    }

    public static ResultadoEnvio de(Tipo tipo, String detalle) {
        return new ResultadoEnvio(tipo, null, detalle);
    }

    public static ResultadoEnvio conOrden(Tipo tipo, String ordenId) {
        return new ResultadoEnvio(tipo, ordenId, null);
    }
}
