package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.reembolso;

import co.condorsal.reembolsos.domain.usecase.reembolso.ReembolsoUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequiredArgsConstructor
@RequestMapping("/reembolsos")
public class ReembolsoController {

    static final String ENCABEZADO_IDEMPOTENCIA = "Idempotency-Key";

    private final ReembolsoTransformer transformer;
    private final ReembolsoUseCase reembolsoUseCase;

    /** La clave se valida en el caso de uso (obligatoria y UUID) para reportarla junto con los demás campos. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<ReembolsoCreadoDTO> crear(@RequestBody SolicitudReembolsoDTO dto,
                                          @RequestHeader(name = ENCABEZADO_IDEMPOTENCIA, required = false) String clave) {
        return reembolsoUseCase.crearReembolso(transformer.toDomain(dto), clave).map(transformer::toCreadoDTO);
    }

    @GetMapping("/{id}")
    public Mono<ReembolsoDTO> consultar(@PathVariable String id) {
        return reembolsoUseCase.consultarReembolso(id).map(transformer::toDTO);
    }
}
