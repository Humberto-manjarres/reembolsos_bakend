package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_web.pago;

import co.condorsal.reembolsos.domain.model.asegurado.DatosPago;
import co.condorsal.reembolsos.domain.model.pago.OrdenPago;
import lombok.Builder;
import lombok.ToString;
import lombok.Value;

/** Cuerpo de POST /spt/v1/ordenes-pago: solo lo que pide el contrato. Documento y cuenta fuera de toString. */
@Value
@Builder
public class SptOrdenPagoRequest {
    String referenciaCliente;
    String tipoDocumento;
    @ToString.Exclude
    String numeroDocumento;
    String bancoCodigo;
    String tipoCuenta;
    @ToString.Exclude
    String numeroCuenta;
    long valor;
    String concepto;

    public static SptOrdenPagoRequest de(OrdenPago orden) {
        DatosPago datos = orden.datosPago();
        return SptOrdenPagoRequest.builder()
                .referenciaCliente(orden.referenciaCliente())
                .tipoDocumento(datos.getTipoDocumento())
                .numeroDocumento(datos.getNumeroDocumento())
                .bancoCodigo(datos.getBanco())
                .tipoCuenta(datos.getTipoCuenta())
                .numeroCuenta(datos.getNumeroCuenta())
                .valor(orden.valor())
                .concepto(orden.concepto())
                .build();
    }
}
