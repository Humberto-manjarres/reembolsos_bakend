package co.condorsal.reembolsos.infraestructure.entry_points.scheduler.pago;

import co.condorsal.reembolsos.domain.usecase.pago.PagoUseCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Disparador del outbox. Spring se suscribe al Mono y, con fixedDelay, el siguiente ciclo empieza cuando
 * termina el anterior. Un fallo se registra y no detiene los ciclos siguientes. Se apaga con
 * SPT_ENVIO_HABILITADO=false.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "spt.envio", name = "habilitado", havingValue = "true", matchIfMissing = true)
public class PagoScheduler {

    private final PagoUseCase pagoUseCase;

    @Scheduled(fixedDelayString = "${spt.intervalo-envio:1s}")
    public Mono<Void> enviarPagosPendientes() {
        return pagoUseCase.enviarPagosPendientes()
                .onErrorResume(error -> {
                    log.error("Falló el ciclo de envío de pagos al SPT", error);
                    return Mono.empty();
                });
    }
}
