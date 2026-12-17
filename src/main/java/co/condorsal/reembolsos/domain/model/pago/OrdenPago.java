package co.condorsal.reembolsos.domain.model.pago;

import co.condorsal.reembolsos.domain.model.asegurado.DatosPago;

/** Lo que se envía al SPT. Los datos sensibles van dentro de DatosPago, que los excluye de toString. */
public record OrdenPago(String referenciaCliente, DatosPago datosPago, long valor, String concepto) {
}
