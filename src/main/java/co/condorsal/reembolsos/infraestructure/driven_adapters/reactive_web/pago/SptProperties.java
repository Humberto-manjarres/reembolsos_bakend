package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_web.pago;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** Conexión al SPT. La llave sale de SPT_API_KEY (sin valor por defecto) y nunca se imprime. */
@ConfigurationProperties(prefix = "spt")
public record SptProperties(String url, String apiKey, Duration timeout) {

    @Override
    public String toString() {
        return "SptProperties[url=" + url + ", timeout=" + timeout + "]";
    }
}
