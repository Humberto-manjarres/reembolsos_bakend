package co.condorsal.reembolsos.domain.model.pago.gateway;

import co.condorsal.reembolsos.domain.model.pago.OrdenPago;
import co.condorsal.reembolsos.domain.model.pago.ResultadoEnvio;
import reactor.core.publisher.Mono;

/** SPT (Sistema de Pagos de Tesorería). Nunca emite error: todo fallo llega como ResultadoEnvio. */
public interface PagoConsumerGateway {

    Mono<ResultadoEnvio> enviarOrden(OrdenPago orden);

    Mono<ResultadoEnvio> consultarOrden(String referenciaCliente);
}
