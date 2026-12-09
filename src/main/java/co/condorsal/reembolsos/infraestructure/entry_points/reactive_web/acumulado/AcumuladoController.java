package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.acumulado;

import co.condorsal.reembolsos.domain.usecase.acumulado.AcumuladoUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
public class AcumuladoController {

    private final AcumuladoTransformer transformer;
    private final AcumuladoUseCase acumuladoUseCase;

    /** fecha opcional en ISO (AAAA-MM-DD); por defecto hoy en Bogotá. Formato inválido → 400. */
    @GetMapping("/asegurados/{aseguradoId}/acumulados")
    public Mono<AcumuladoDTO> consultar(@PathVariable String aseguradoId,
                                        @RequestParam(required = false) LocalDate fecha) {
        return acumuladoUseCase.consultarAcumulados(aseguradoId, fecha).map(transformer::toDTO);
    }
}
