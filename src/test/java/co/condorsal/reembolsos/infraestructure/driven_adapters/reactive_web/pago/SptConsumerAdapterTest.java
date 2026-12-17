package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_web.pago;

import co.condorsal.reembolsos.domain.model.asegurado.DatosPago;
import co.condorsal.reembolsos.domain.model.pago.OrdenPago;
import co.condorsal.reembolsos.domain.model.pago.ResultadoEnvio;
import co.condorsal.reembolsos.domain.model.pago.ResultadoEnvio.Tipo;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SptConsumerAdapter real contra un HttpServer del JDK: cada estado HTTP → ResultadoEnvio, sin lanzar errores. */
class SptConsumerAdapterTest {

    private static final String LLAVE = "llave-de-prueba";
    private static final OrdenPago ORDEN = new OrdenPago("RB0009", DatosPago.builder()
            .tipoDocumento("CC").numeroDocumento("1012345678").banco("007").tipoCuenta("AHORROS")
            .numeroCuenta("987654321").build(), 160_000, "Reembolso RB0009");

    private HttpServer server;
    private final AtomicReference<String> metodo = new AtomicReference<>();
    private final AtomicReference<String> uri = new AtomicReference<>();
    private final AtomicReference<String> llave = new AtomicReference<>();
    private final AtomicReference<String> cuerpoRecibido = new AtomicReference<>();
    private volatile int estado = 201;
    private volatile String cuerpo = "{\"ordenId\":\"OP-1\",\"estado\":\"RECIBIDA\"}";
    private volatile long demoraMs = 0;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            metodo.set(exchange.getRequestMethod());
            uri.set(exchange.getRequestURI().toString());
            llave.set(exchange.getRequestHeaders().getFirst("X-Api-Key"));
            cuerpoRecibido.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            esperar(demoraMs);
            byte[] respuesta = cuerpo.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(estado, respuesta.length == 0 ? -1 : respuesta.length);
            if (respuesta.length > 0) {
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(respuesta);
                }
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private SptConsumerAdapter adapter(Duration timeout) {
        return new SptConsumerAdapter(new SptProperties("http://localhost:" + server.getAddress().getPort(), LLAVE, timeout));
    }

    /** Timeout amplio: la primera conexión de Netty en la JVM puede tardar varios segundos. */
    private SptConsumerAdapter adapter() {
        return adapter(Duration.ofSeconds(10));
    }

    private void responder(int estado, String cuerpo) {
        this.estado = estado;
        this.cuerpo = cuerpo;
    }

    private static void esperar(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void post201EsCreadaYEnviaSoloLosCamposDelContratoConLaLlave() {
        StepVerifier.create(adapter().enviarOrden(ORDEN))
                .expectNext(ResultadoEnvio.conOrden(Tipo.CREADA, "OP-1"))
                .verifyComplete();

        assertThat(metodo.get()).isEqualTo("POST");
        assertThat(uri.get()).isEqualTo("/spt/v1/ordenes-pago");
        assertThat(llave.get()).isEqualTo(LLAVE);
        assertThat(cuerpoRecibido.get())
                .contains("\"referenciaCliente\":\"RB0009\"", "\"tipoDocumento\":\"CC\"",
                        "\"numeroDocumento\":\"1012345678\"", "\"bancoCodigo\":\"007\"", "\"tipoCuenta\":\"AHORROS\"",
                        "\"numeroCuenta\":\"987654321\"", "\"valor\":160000", "\"concepto\":\"Reembolso RB0009\"");
    }

    @Test
    void post409EsDuplicadaConElOrdenIdOriginal() {
        responder(409, "{\"ordenId\":\"OP-ORIGINAL\"}");

        StepVerifier.create(adapter().enviarOrden(ORDEN))
                .expectNext(ResultadoEnvio.conOrden(Tipo.DUPLICADA, "OP-ORIGINAL"))
                .verifyComplete();
    }

    @Test
    void post201SinOrdenIdEsAmbiguo() {
        responder(201, "{}");

        StepVerifier.create(adapter().enviarOrden(ORDEN))
                .expectNextMatches(r -> r.tipo() == Tipo.AMBIGUO && r.ordenId() == null)
                .verifyComplete();
    }

    @Test
    void post400EsRechazada() {
        responder(400, "{\"errores\":[\"numeroCuenta\"]}");

        StepVerifier.create(adapter().enviarOrden(ORDEN))
                .expectNextMatches(r -> r.tipo() == Tipo.RECHAZADA)
                .verifyComplete();
    }

    @Test
    void error503ConCodigoFueraDeHorario() {
        responder(503, "{\"codigo\":\"FUERA_DE_HORARIO\"}");

        StepVerifier.create(adapter().enviarOrden(ORDEN))
                .expectNextMatches(r -> r.tipo() == Tipo.FUERA_DE_HORARIO)
                .verifyComplete();
    }

    @Test
    void otro503EsAmbiguo() {
        responder(503, "{\"codigo\":\"NO_DISPONIBLE\"}");

        StepVerifier.create(adapter().enviarOrden(ORDEN))
                .expectNextMatches(r -> r.tipo() == Tipo.AMBIGUO)
                .verifyComplete();
    }

    @Test
    void error500EsAmbiguo() {
        responder(500, "");

        StepVerifier.create(adapter().enviarOrden(ORDEN))
                .expectNextMatches(r -> r.tipo() == Tipo.AMBIGUO)
                .verifyComplete();
    }

    @Test
    void error401EsNoAutorizado() {
        responder(401, "");

        StepVerifier.create(adapter().enviarOrden(ORDEN))
                .expectNextMatches(r -> r.tipo() == Tipo.NO_AUTORIZADO)
                .verifyComplete();
    }

    @Test
    void timeoutEsAmbiguo() {
        SptConsumerAdapter adapter = adapter();
        StepVerifier.create(adapter.consultarOrden("CALENTAR")).expectNextCount(1).verifyComplete();
        demoraMs = 1_500;

        StepVerifier.create(adapter(Duration.ofMillis(300)).enviarOrden(ORDEN))
                .expectNextMatches(r -> r.tipo() == Tipo.AMBIGUO && "TimeoutException".equals(r.detalle()))
                .verifyComplete();
    }

    @Test
    void sinServidorEsAmbiguo() {
        SptConsumerAdapter adapter = adapter();
        server.stop(0);

        StepVerifier.create(adapter.enviarOrden(ORDEN))
                .expectNextMatches(r -> r.tipo() == Tipo.AMBIGUO)
                .verifyComplete();
    }

    @Test
    void getConOrdenesEsEncontrada() {
        responder(200, "[{\"ordenId\":\"OP-7\",\"estado\":\"RECIBIDA\",\"valor\":160000}]");

        StepVerifier.create(adapter().consultarOrden("RB0009"))
                .expectNext(ResultadoEnvio.conOrden(Tipo.ENCONTRADA, "OP-7"))
                .verifyComplete();

        assertThat(metodo.get()).isEqualTo("GET");
        assertThat(uri.get()).isEqualTo("/spt/v1/ordenes-pago?referenciaCliente=RB0009");
        assertThat(llave.get()).isEqualTo(LLAVE);
    }

    @Test
    void getVacioEsNoEncontrada() {
        responder(200, "[]");

        StepVerifier.create(adapter().consultarOrden("RB0009"))
                .expectNextMatches(r -> r.tipo() == Tipo.NO_ENCONTRADA)
                .verifyComplete();
    }

    @Test
    void getConErrorEsAmbiguo() {
        responder(502, "");

        StepVerifier.create(adapter().consultarOrden("RB0009"))
                .expectNextMatches(r -> r.tipo() == Tipo.AMBIGUO)
                .verifyComplete();
    }

    @Test
    void sinLlaveDeApiNoArranca() {
        assertThatThrownBy(() -> new SptConsumerAdapter(new SptProperties("http://localhost:1", " ", Duration.ofSeconds(1))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SptConsumerAdapter(new SptProperties("http://localhost:1", "${SPT_API_KEY}", Duration.ofSeconds(1))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void toStringNoExponeDatosSensiblesNiLaLlave() {
        assertThat(SptOrdenPagoRequest.de(ORDEN).toString()).doesNotContain("1012345678").doesNotContain("987654321");
        assertThat(new SptProperties("http://spt", LLAVE, Duration.ofSeconds(10)).toString()).doesNotContain(LLAVE);
    }
}
