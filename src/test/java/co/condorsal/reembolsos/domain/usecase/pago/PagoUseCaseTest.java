package co.condorsal.reembolsos.domain.usecase.pago;

import co.condorsal.reembolsos.domain.model.asegurado.DatosPago;
import co.condorsal.reembolsos.domain.model.asegurado.gateway.AseguradoGateway;
import co.condorsal.reembolsos.domain.model.pago.EstadoEnvio;
import co.condorsal.reembolsos.domain.model.pago.HorarioSpt;
import co.condorsal.reembolsos.domain.model.pago.OrdenPago;
import co.condorsal.reembolsos.domain.model.pago.PagoPendiente;
import co.condorsal.reembolsos.domain.model.pago.ResultadoEnvio;
import co.condorsal.reembolsos.domain.model.pago.ResultadoEnvio.Tipo;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoConsumerGateway;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoPendienteGateway;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.ReembolsoGateway;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.TransaccionGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PagoUseCaseTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    /** Martes 10:00 en Bogotá: dentro del horario. */
    private static final LocalDateTime MARTES_10 = LocalDateTime.parse("2026-03-10T10:00:00");
    private static final HorarioSpt HORARIO = new HorarioSpt(
            EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY), LocalTime.of(6, 0), LocalTime.of(20, 0));
    private static final DatosPago DATOS = DatosPago.builder()
            .tipoDocumento("CC").numeroDocumento("1012345678").banco("007").tipoCuenta("AHORROS")
            .numeroCuenta("123456789").build();

    @Mock private PagoPendienteGateway pagoPendienteGateway;
    @Mock private PagoConsumerGateway pagoConsumerGateway;
    @Mock private AseguradoGateway aseguradoGateway;
    @Mock private ReembolsoGateway reembolsoGateway;
    @Mock private TransaccionGateway transaccionGateway;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void gatewaysPorDefecto() {
        lenient().when(transaccionGateway.enTransaccion(any()))
                .thenAnswer(inv -> ((Supplier<Mono<?>>) inv.getArgument(0)).get());
        lenient().when(pagoPendienteGateway.reservarCupoEnvio()).thenReturn(Mono.just(true));
        lenient().when(aseguradoGateway.consultarDatosPago(anyString())).thenReturn(Mono.just(DATOS));
        lenient().when(pagoPendienteGateway.marcarEnviada(any(), anyString())).thenReturn(Mono.empty());
        lenient().when(reembolsoGateway.registrarOrdenPago(anyString(), anyString())).thenReturn(Mono.empty());
        lenient().when(pagoPendienteGateway.reprogramar(any(), any(), any(), anyInt(), any())).thenReturn(Mono.empty());
        lenient().when(pagoPendienteGateway.marcarFallida(any(), anyInt(), any())).thenReturn(Mono.empty());
    }

    private PagoUseCase useCase(Clock clock) {
        return new PagoUseCase(pagoPendienteGateway, pagoConsumerGateway, aseguradoGateway, reembolsoGateway,
                transaccionGateway, HORARIO, clock);
    }

    private PagoUseCase useCase(LocalDateTime ahora) {
        return useCase(Clock.fixed(ahora.atZone(BOGOTA).toInstant(), BOGOTA));
    }

    private static Instant instante(LocalDateTime momento) {
        return momento.atZone(BOGOTA).toInstant();
    }

    private static PagoPendiente pago(String reembolsoId, EstadoEnvio estado, int intentos) {
        String referencia = reembolsoId.replace("-", "");
        return new PagoPendiente(1L, reembolsoId, "ASE-01", referencia, 160_000, "Reembolso " + referencia, estado, intentos);
    }

    private void reclamar(PagoPendiente... pagos) {
        when(pagoPendienteGateway.reclamarPendientes(PagoUseCase.MAX_LLAMADAS_POR_CICLO, PagoUseCase.LEASE))
                .thenReturn(Flux.just(pagos));
    }

    private void respuestaPost(ResultadoEnvio resultado) {
        when(pagoConsumerGateway.enviarOrden(any())).thenReturn(Mono.just(resultado));
    }

    @Test
    void fueraDelHorarioNoReservaCupoNiReclama() {
        StepVerifier.create(useCase(LocalDateTime.parse("2026-03-08T10:00:00")).enviarPagosPendientes()) // domingo
                .verifyComplete();

        verifyNoInteractions(pagoPendienteGateway, pagoConsumerGateway, aseguradoGateway, reembolsoGateway);
    }

    @Test
    void sinCupoNoReclamaNiLlamaAlSpt() {
        when(pagoPendienteGateway.reservarCupoEnvio()).thenReturn(Mono.just(false));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway, never()).reclamarPendientes(anyInt(), any());
        verifyNoInteractions(pagoConsumerGateway);
    }

    @Test
    void post201ConfirmaOutboxYReembolsoEnUnaTransaccion() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.PENDIENTE, 0);
        reclamar(pago);
        respuestaPost(ResultadoEnvio.conOrden(Tipo.CREADA, "OP-1"));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        ArgumentCaptor<OrdenPago> orden = ArgumentCaptor.forClass(OrdenPago.class);
        verify(pagoConsumerGateway).enviarOrden(orden.capture());
        assertThat(orden.getValue()).isEqualTo(new OrdenPago("RB0009", DATOS, 160_000, "Reembolso RB0009"));
        InOrder enOrden = inOrder(transaccionGateway, pagoPendienteGateway, reembolsoGateway);
        enOrden.verify(transaccionGateway).enTransaccion(any());
        enOrden.verify(pagoPendienteGateway).marcarEnviada(pago, "OP-1");
        enOrden.verify(reembolsoGateway).registrarOrdenPago("RB-0009", "OP-1");
        verify(pagoPendienteGateway, never()).reprogramar(any(), any(), any(), anyInt(), any());
        verify(pagoConsumerGateway, never()).consultarOrden(anyString());
    }

    @Test
    void post409EsExitoConElOrdenIdOriginal() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.PENDIENTE, 0);
        reclamar(pago);
        respuestaPost(ResultadoEnvio.conOrden(Tipo.DUPLICADA, "OP-ORIGINAL"));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).marcarEnviada(pago, "OP-ORIGINAL");
        verify(reembolsoGateway).registrarOrdenPago("RB-0009", "OP-ORIGINAL");
    }

    @Test
    void post400MarcaFallidaSinReintentar() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.PENDIENTE, 0);
        reclamar(pago);
        respuestaPost(ResultadoEnvio.de(Tipo.RECHAZADA, "SPT rechazó la orden (HTTP 400)"));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).marcarFallida(pago, 1, "SPT rechazó la orden (HTTP 400)");
        verify(pagoPendienteGateway, never()).marcarEnviada(any(), anyString());
        verify(pagoPendienteGateway, never()).reprogramar(any(), any(), any(), anyInt(), any());
        verifyNoInteractions(reembolsoGateway);
    }

    @Test
    void ambiguoPasaAVerificarConBackoffYCuentaIntento() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.PENDIENTE, 0);
        reclamar(pago);
        respuestaPost(ResultadoEnvio.de(Tipo.AMBIGUO, "TimeoutException"));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).reprogramar(pago, EstadoEnvio.VERIFICAR,
                instante(MARTES_10).plusSeconds(30), 1, "TimeoutException");
        verifyNoInteractions(reembolsoGateway);
    }

    @Test
    void noAutorizadoConservaElEstadoYReintentaConBackoff() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.PENDIENTE, 2);
        reclamar(pago);
        respuestaPost(ResultadoEnvio.de(Tipo.NO_AUTORIZADO, "HTTP 401"));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).reprogramar(pago, EstadoEnvio.PENDIENTE,
                instante(MARTES_10).plusSeconds(120), 3, "HTTP 401");
    }

    @Test
    void fueraDeHorarioDelSptReprogramaALaProximaAperturaSinContarIntento() {
        // El ciclo empieza el sábado 19:59:59 (abierto) y la respuesta llega a las 20:00:01 (cerrado).
        Instant[] ahora = {instante(LocalDateTime.parse("2026-03-07T19:59:59"))};
        Clock reloj = new Clock() {
            @Override public ZoneId getZone() { return BOGOTA; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return ahora[0]; }
        };
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.PENDIENTE, 3);
        reclamar(pago);
        when(pagoConsumerGateway.enviarOrden(any())).thenAnswer(inv -> {
            ahora[0] = instante(LocalDateTime.parse("2026-03-07T20:00:01"));
            return Mono.just(ResultadoEnvio.de(Tipo.FUERA_DE_HORARIO, "FUERA_DE_HORARIO"));
        });

        StepVerifier.create(useCase(reloj).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).reprogramar(pago, EstadoEnvio.PENDIENTE,
                instante(LocalDateTime.parse("2026-03-09T06:00:00")), 3, "FUERA_DE_HORARIO"); // lunes 06:00
    }

    @Test
    void fueraDeHorarioConElRelojLocalAbiertoReintentaPronto() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.PENDIENTE, 0);
        reclamar(pago);
        respuestaPost(ResultadoEnvio.de(Tipo.FUERA_DE_HORARIO, "FUERA_DE_HORARIO"));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).reprogramar(pago, EstadoEnvio.PENDIENTE,
                instante(MARTES_10).plusSeconds(30), 0, "FUERA_DE_HORARIO");
    }

    @Test
    void verificarConOrdenEncontradaConfirmaSinReenviar() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.VERIFICAR, 1);
        reclamar(pago);
        when(pagoConsumerGateway.consultarOrden("RB0009")).thenReturn(Mono.just(ResultadoEnvio.conOrden(Tipo.ENCONTRADA, "OP-7")));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).marcarEnviada(pago, "OP-7");
        verify(reembolsoGateway).registrarOrdenPago("RB-0009", "OP-7");
        verify(pagoConsumerGateway, never()).enviarOrden(any());
        verifyNoInteractions(aseguradoGateway);
    }

    @Test
    void verificarSinOrdenVuelveAPendienteDeInmediato() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.VERIFICAR, 1);
        reclamar(pago);
        when(pagoConsumerGateway.consultarOrden("RB0009")).thenReturn(Mono.just(ResultadoEnvio.de(Tipo.NO_ENCONTRADA, null)));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).reprogramar(pago, EstadoEnvio.PENDIENTE, instante(MARTES_10), 1, null);
        verify(pagoConsumerGateway, never()).enviarOrden(any());
    }

    @Test
    void verificarConConsultaFallidaSigueEnVerificar() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.VERIFICAR, 1);
        reclamar(pago);
        when(pagoConsumerGateway.consultarOrden("RB0009")).thenReturn(Mono.just(ResultadoEnvio.de(Tipo.AMBIGUO, "HTTP 500")));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).reprogramar(pago, EstadoEnvio.VERIFICAR,
                instante(MARTES_10).plusSeconds(60), 2, "HTTP 500");
        verify(pagoConsumerGateway, never()).enviarOrden(any());
    }

    @Test
    void alAlcanzarElMaximoDeIntentosMarcaFallida() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.VERIFICAR, PagoUseCase.MAX_INTENTOS - 1);
        reclamar(pago);
        when(pagoConsumerGateway.consultarOrden("RB0009")).thenReturn(Mono.just(ResultadoEnvio.de(Tipo.AMBIGUO, "HTTP 503")));

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).marcarFallida(pago, PagoUseCase.MAX_INTENTOS, "HTTP 503");
        verify(pagoPendienteGateway, never()).reprogramar(any(), any(), any(), anyInt(), any());
    }

    @Test
    void sinDatosDePagoMarcaFallidaSinLlamarAlSpt() {
        PagoPendiente pago = pago("RB-0009", EstadoEnvio.PENDIENTE, 0);
        reclamar(pago);
        when(aseguradoGateway.consultarDatosPago("ASE-01")).thenReturn(Mono.empty());

        StepVerifier.create(useCase(MARTES_10).enviarPagosPendientes()).verifyComplete();

        verify(pagoPendienteGateway).marcarFallida(pago, 0, PagoUseCase.SIN_DATOS_PAGO);
        verifyNoInteractions(pagoConsumerGateway);
    }

    @Test
    void losIniciosSeEspacian200Ms() {
        reclamar(pago("RB-0009", EstadoEnvio.PENDIENTE, 0), pago("RB-0010", EstadoEnvio.PENDIENTE, 0),
                pago("RB-0011", EstadoEnvio.PENDIENTE, 0));
        respuestaPost(ResultadoEnvio.conOrden(Tipo.CREADA, "OP-1"));
        PagoUseCase useCase = useCase(MARTES_10);

        StepVerifier.withVirtualTime(useCase::enviarPagosPendientes)
                .expectSubscription()
                .then(() -> verify(pagoConsumerGateway, times(1)).enviarOrden(any()))
                .thenAwait(Duration.ofMillis(199))
                .then(() -> verify(pagoConsumerGateway, times(1)).enviarOrden(any()))
                .thenAwait(Duration.ofMillis(1))
                .then(() -> verify(pagoConsumerGateway, times(2)).enviarOrden(any()))
                .thenAwait(Duration.ofMillis(200))
                .then(() -> verify(pagoConsumerGateway, times(3)).enviarOrden(any()))
                .verifyComplete();
    }

    @Test
    void elFalloDeUnaFilaNoCancelaLasDemasYSaleAlFinal() {
        PagoPendiente primero = pago("RB-0009", EstadoEnvio.PENDIENTE, 0);
        PagoPendiente segundo = new PagoPendiente(2L, "RB-0010", "ASE-01", "RB0010", 50_000, "Reembolso RB0010",
                EstadoEnvio.PENDIENTE, 0);
        reclamar(primero, segundo);
        respuestaPost(ResultadoEnvio.conOrden(Tipo.CREADA, "OP-1"));
        when(pagoPendienteGateway.marcarEnviada(eq(primero), anyString()))
                .thenReturn(Mono.error(new IllegalStateException("BD caída")));
        PagoUseCase useCase = useCase(MARTES_10);

        StepVerifier.withVirtualTime(useCase::enviarPagosPendientes)
                .thenAwait(Duration.ofMillis(200))
                .expectError(IllegalStateException.class)
                .verify();

        verify(pagoPendienteGateway).marcarEnviada(segundo, "OP-1");
        verify(reembolsoGateway).registrarOrdenPago("RB-0010", "OP-1");
        verify(reembolsoGateway, never()).registrarOrdenPago(eq("RB-0009"), anyString());
    }

    @Test
    void backoffExponencialDe30SegundosHasta30Minutos() {
        assertThat(PagoUseCase.backoff(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(PagoUseCase.backoff(2)).isEqualTo(Duration.ofSeconds(60));
        assertThat(PagoUseCase.backoff(6)).isEqualTo(Duration.ofSeconds(960));
        assertThat(PagoUseCase.backoff(7)).isEqualTo(Duration.ofMinutes(30));
        assertThat(PagoUseCase.backoff(40)).isEqualTo(Duration.ofMinutes(30));
    }
}
