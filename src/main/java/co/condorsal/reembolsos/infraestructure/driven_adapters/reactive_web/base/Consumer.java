package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_web.base;

import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.function.Function;

/**
 * Base WebClient. Sin wiretap ni filtros de log: los cuerpos llevan datos sensibles.
 * Los métodos entregan la respuesta completa para que cada adapter traduzca el estado HTTP.
 */
public abstract class Consumer {

    protected final WebClient webClient;

    protected Consumer(String baseUrl, java.util.function.Consumer<HttpHeaders> encabezados) {
        this.webClient = WebClient.builder().baseUrl(baseUrl).defaultHeaders(encabezados).build();
    }

    /** GET a una plantilla de URI: las variables {nombre} se expanden y codifican. */
    protected <R> Mono<R> getRequest(String uri, Function<ClientResponse, Mono<R>> interpretar, Object... uriVariables) {
        return webClient.get().uri(uri, uriVariables).exchangeToMono(interpretar);
    }

    protected <B, R> Mono<R> postRequest(String uri, B body, Function<ClientResponse, Mono<R>> interpretar) {
        return webClient.post().uri(uri).bodyValue(body).exchangeToMono(interpretar);
    }
}
