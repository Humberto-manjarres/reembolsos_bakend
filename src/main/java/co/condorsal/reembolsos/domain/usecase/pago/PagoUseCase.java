package co.condorsal.reembolsos.domain.usecase.pago;

import co.condorsal.reembolsos.domain.model.asegurado.gateway.AseguradoGateway;
import co.condorsal.reembolsos.domain.model.pago.EstadoEnvio;
import co.condorsal.reembolsos.domain.model.pago.HorarioSpt;
import co.condorsal.reembolsos.domain.model.pago.OrdenPago;
import co.condorsal.reembolsos.domain.model.pago.PagoPendiente;
import co.condorsal.reembolsos.domain.model.pago.ResultadoEnvio;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoConsumerGateway;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoPendienteGateway;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.ReembolsoGateway;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.TransaccionGateway;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;

/**
 * Envía al SPT las órdenes del outbox. Por ciclo: horario → cupo global → reclamo (SKIP LOCKED) →
 * una llamada por fila (POST si PENDIENTE, GET si VERIFICAR) con inicios espaciados → transición.
 * Tras un resultado ambiguo nunca se reenvía el POST sin consultar antes (DISENO §5.2).
 */
@RequiredArgsConstructor
public class PagoUseCase {

    static final int MAX_LLAMADAS_POR_CICLO = 5;
    static final Duration ESPACIADO_ENTRE_LLAMADAS = Duration.ofMillis(200);
    static final Duration LEASE = Duration.ofSeconds(60);
    static final int MAX_INTENTOS = 12;
    static final Duration BACKOFF_INICIAL = Duration.ofSeconds(30);
    static final Duration BACKOFF_MAXIMO = Duration.ofMinutes(30);
    static final String SIN_DATOS_PAGO = "Asegurado sin datos de pago";

    private final PagoPendienteGateway pagoPendienteGateway;
    private final PagoConsumerGateway pagoConsumerGateway;
    private final AseguradoGateway aseguradoGateway;
    private final ReembolsoGateway reembolsoGateway;
    private final TransaccionGateway transaccionGateway;
    private final HorarioSpt horario;
    private final Clock clock;

    public Mono<Void> enviarPagosPendientes() {
        if (!horario.permiteEnvio(LocalDateTime.now(clock))) {
            return Mono.empty();
        }
        return pagoPendienteGateway.reservarCupoEnvio()
                .filter(Boolean::booleanValue)
                .flatMapMany(cupo -> pagoPendienteGateway.reclamarPendientes(MAX_LLAMADAS_POR_CICLO, LEASE))
                .index()
                // delayError: el fallo de una fila no cancela las demás; el error sale al final del ciclo.
                .flatMapDelayError(fila -> iniciarEn(fila.getT1(), fila.getT2()), MAX_LLAMADAS_POR_CICLO, 1)
                .then();
    }

    /** Inicios espaciados 200 ms (el primero inmediato): nunca más de 5 inicios en un segundo. */
    private Mono<Void> iniciarEn(long posicion, PagoPendiente pago) {
        if (posicion == 0) {
            return procesar(pago);
        }
        return Mono.delay(ESPACIADO_ENTRE_LLAMADAS.multipliedBy(posicion)).then(Mono.defer(() -> procesar(pago)));
    }

    private Mono<Void> procesar(PagoPendiente pago) {
        return pago.estado() == EstadoEnvio.VERIFICAR ? verificar(pago) : enviar(pago);
    }

    private Mono<Void> enviar(PagoPendiente pago) {
        return aseguradoGateway.consultarDatosPago(pago.aseguradoId())
                .flatMap(datos -> pagoConsumerGateway.enviarOrden(
                                new OrdenPago(pago.referenciaCliente(), datos, pago.valor(), pago.concepto()))
                        .flatMap(resultado -> aplicarResultadoEnvio(pago, resultado))
                        .thenReturn(Boolean.TRUE))
                .switchIfEmpty(Mono.defer(() ->
                        pagoPendienteGateway.marcarFallida(pago, pago.intentos(), SIN_DATOS_PAGO).thenReturn(Boolean.FALSE)))
                .then();
    }

    private Mono<Void> verificar(PagoPendiente pago) {
        return pagoConsumerGateway.consultarOrden(pago.referenciaCliente())
                .flatMap(resultado -> aplicarResultadoConsulta(pago, resultado));
    }

    private Mono<Void> aplicarResultadoEnvio(PagoPendiente pago, ResultadoEnvio resultado) {
        return switch (resultado.tipo()) {
            case CREADA, DUPLICADA -> confirmar(pago, resultado.ordenId());
            case RECHAZADA -> pagoPendienteGateway.marcarFallida(pago, pago.intentos() + 1, resultado.detalle());
            case FUERA_DE_HORARIO -> reprogramarFueraDeHorario(pago, resultado.detalle());
            case NO_AUTORIZADO -> reintentarConBackoff(pago, pago.estado(), resultado.detalle());
            default -> reintentarConBackoff(pago, EstadoEnvio.VERIFICAR, resultado.detalle());
        };
    }

    private Mono<Void> aplicarResultadoConsulta(PagoPendiente pago, ResultadoEnvio resultado) {
        return switch (resultado.tipo()) {
            case ENCONTRADA -> confirmar(pago, resultado.ordenId());
            case NO_ENCONTRADA -> pagoPendienteGateway.reprogramar(pago, EstadoEnvio.PENDIENTE, clock.instant(),
                    pago.intentos(), null);
            case FUERA_DE_HORARIO -> reprogramarFueraDeHorario(pago, resultado.detalle());
            default -> reintentarConBackoff(pago, EstadoEnvio.VERIFICAR, resultado.detalle());
        };
    }

    /** ENVIADA en el outbox y en el reembolso, juntos o ninguno. */
    private Mono<Void> confirmar(PagoPendiente pago, String ordenId) {
        return transaccionGateway.enTransaccion(() -> pagoPendienteGateway.marcarEnviada(pago, ordenId)
                .then(Mono.defer(() -> reembolsoGateway.registrarOrdenPago(pago.reembolsoId(), ordenId))));
    }

    /**
     * No cuenta intento. Si para el reloj local el SPT está abierto (diferencia de relojes en el borde de la
     * ventana), reintenta tras el backoff inicial en vez de esperar a la apertura del día siguiente.
     */
    private Mono<Void> reprogramarFueraDeHorario(PagoPendiente pago, String detalle) {
        LocalDateTime ahora = LocalDateTime.now(clock);
        Instant proximo = horario.permiteEnvio(ahora)
                ? clock.instant().plus(BACKOFF_INICIAL)
                : horario.proximaApertura(ahora).atZone(clock.getZone()).toInstant();
        return pagoPendienteGateway.reprogramar(pago, pago.estado(), proximo, pago.intentos(), detalle);
    }

    private Mono<Void> reintentarConBackoff(PagoPendiente pago, EstadoEnvio estado, String detalle) {
        int intentos = pago.intentos() + 1;
        if (intentos >= MAX_INTENTOS) {
            return pagoPendienteGateway.marcarFallida(pago, intentos, detalle);
        }
        return pagoPendienteGateway.reprogramar(pago, estado, clock.instant().plus(backoff(intentos)), intentos, detalle);
    }

    /** 30 s · 2^(intentos−1), con máximo de 30 min. */
    static Duration backoff(int intentos) {
        int exponente = Math.min(intentos - 1, 16);
        Duration espera = BACKOFF_INICIAL.multipliedBy(1L << exponente);
        return espera.compareTo(BACKOFF_MAXIMO) > 0 ? BACKOFF_MAXIMO : espera;
    }
}
