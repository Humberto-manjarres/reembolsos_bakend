package co.condorsal.reembolsos.infraestructure.entry_points.scheduler.pago;

import co.condorsal.reembolsos.domain.usecase.pago.PagoUseCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PagoSchedulerTest {

    @Mock private PagoUseCase pagoUseCase;
    @InjectMocks private PagoScheduler scheduler;

    @Test
    void delegaEnElCasoDeUso() {
        when(pagoUseCase.enviarPagosPendientes()).thenReturn(Mono.empty());

        StepVerifier.create(scheduler.enviarPagosPendientes()).verifyComplete();

        verify(pagoUseCase).enviarPagosPendientes();
    }

    @Test
    void unFalloDelCicloNoSePropagaParaNoDetenerLosSiguientes() {
        when(pagoUseCase.enviarPagosPendientes()).thenReturn(Mono.error(new IllegalStateException("BD caída")));

        StepVerifier.create(scheduler.enviarPagosPendientes()).verifyComplete();
    }
}
