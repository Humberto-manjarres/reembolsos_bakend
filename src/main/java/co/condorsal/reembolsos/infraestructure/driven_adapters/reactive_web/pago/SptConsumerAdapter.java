package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_web.pago;

import co.condorsal.reembolsos.domain.model.pago.OrdenPago;
import co.condorsal.reembolsos.domain.model.pago.ResultadoEnvio;
import co.condorsal.reembolsos.domain.model.pago.ResultadoEnvio.Tipo;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoConsumerGateway;
import co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_web.base.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientResponse;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;

/**
 * Cliente del SPT. Timeout por llamada y sin reintentos (los gobierna el outbox). Traduce cada respuesta a
 * ResultadoEnvio y nunca emite error. Logs con referencia y estado HTTP, nunca cuerpos ni la llave.
 */
@Slf4j
@Component
public class SptConsumerAdapter extends Consumer implements PagoConsumerGateway {

    static final String RUTA_ORDENES = "/spt/v1/ordenes-pago";
    static final String RUTA_CONSULTA = RUTA_ORDENES + "?referenciaCliente={referenciaCliente}";
    static final String ENCABEZADO_API_KEY = "X-Api-Key";
    static final String CODIGO_FUERA_DE_HORARIO = "FUERA_DE_HORARIO";

    private final Duration timeout;

    public SptConsumerAdapter(SptProperties propiedades) {
        super(propiedades.url(), encabezados -> {
            encabezados.set(ENCABEZADO_API_KEY, propiedades.apiKey());
            encabezados.setAccept(List.of(MediaType.APPLICATION_JSON));
        });
        if (propiedades.apiKey() == null || propiedades.apiKey().isBlank() || propiedades.apiKey().startsWith("${")) {
            throw new IllegalStateException("Falta la variable de entorno SPT_API_KEY");
        }
        this.timeout = propiedades.timeout();
    }

    @Override
    public Mono<ResultadoEnvio> enviarOrden(OrdenPago orden) {
        String referencia = orden.referenciaCliente();
        return postRequest(RUTA_ORDENES, SptOrdenPagoRequest.de(orden), respuesta -> interpretarEnvio(respuesta, referencia))
                .timeout(timeout)
                .onErrorResume(error -> ambiguo(referencia, "POST", error));
    }

    @Override
    public Mono<ResultadoEnvio> consultarOrden(String referenciaCliente) {
        return getRequest(RUTA_CONSULTA, respuesta -> interpretarConsulta(respuesta, referenciaCliente), referenciaCliente)
                .timeout(timeout)
                .onErrorResume(error -> ambiguo(referenciaCliente, "GET", error));
    }

    private Mono<ResultadoEnvio> interpretarEnvio(ClientResponse respuesta, String referencia) {
        int estado = respuesta.statusCode().value();
        return switch (estado) {
            case 201 -> conOrden(respuesta, Tipo.CREADA);
            case 409 -> conOrden(respuesta, Tipo.DUPLICADA);
            case 400 -> respuesta.releaseBody().thenReturn(ResultadoEnvio.de(Tipo.RECHAZADA, "SPT rechazó la orden (HTTP 400)"));
            default -> comun(respuesta, estado, referencia);
        };
    }

    private Mono<ResultadoEnvio> interpretarConsulta(ClientResponse respuesta, String referencia) {
        int estado = respuesta.statusCode().value();
        if (estado != 200) {
            return comun(respuesta, estado, referencia);
        }
        return respuesta.bodyToFlux(SptOrdenPagoResponse.class)
                .filter(orden -> orden.ordenId() != null)
                .next()
                .map(orden -> ResultadoEnvio.conOrden(Tipo.ENCONTRADA, orden.ordenId()))
                .defaultIfEmpty(ResultadoEnvio.de(Tipo.NO_ENCONTRADA, null));
    }

    /** 201/409 sin ordenId no confirman nada: se tratan como ambiguos y se verifican con el GET. */
    private static Mono<ResultadoEnvio> conOrden(ClientResponse respuesta, Tipo tipo) {
        return respuesta.bodyToMono(SptOrdenPagoResponse.class)
                .filter(orden -> orden.ordenId() != null)
                .map(orden -> ResultadoEnvio.conOrden(tipo, orden.ordenId()))
                .defaultIfEmpty(ResultadoEnvio.de(Tipo.AMBIGUO, "HTTP " + respuesta.statusCode().value() + " sin ordenId"));
    }

    private static Mono<ResultadoEnvio> comun(ClientResponse respuesta, int estado, String referencia) {
        if (estado == 401 || estado == 403) {
            log.error("El SPT rechazó la llave de API (HTTP {}) para la referencia {}: revisar SPT_API_KEY", estado, referencia);
            return respuesta.releaseBody().thenReturn(ResultadoEnvio.de(Tipo.NO_AUTORIZADO, "HTTP " + estado));
        }
        if (estado == 503) {
            return respuesta.bodyToMono(String.class)
                    .defaultIfEmpty("")
                    .map(cuerpo -> cuerpo.contains(CODIGO_FUERA_DE_HORARIO)
                            ? ResultadoEnvio.de(Tipo.FUERA_DE_HORARIO, CODIGO_FUERA_DE_HORARIO)
                            : ResultadoEnvio.de(Tipo.AMBIGUO, "HTTP 503"));
        }
        return respuesta.releaseBody().thenReturn(ResultadoEnvio.de(Tipo.AMBIGUO, "HTTP " + estado));
    }

    private static Mono<ResultadoEnvio> ambiguo(String referencia, String operacion, Throwable error) {
        log.warn("{} al SPT sin respuesta clara para la referencia {}: {}", operacion, referencia, error.getClass().getSimpleName());
        return Mono.just(ResultadoEnvio.de(Tipo.AMBIGUO, error.getClass().getSimpleName()));
    }
}
