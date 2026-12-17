package co.condorsal.reembolsos.domain.usecase.acumulado;

import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoAsegurado;
import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.ClaveDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.ResumenAcumulado;
import co.condorsal.reembolsos.domain.model.acumulado.gateway.AcumuladoGateway;
import co.condorsal.reembolsos.domain.model.asegurado.Asegurado;
import co.condorsal.reembolsos.domain.model.asegurado.gateway.AseguradoGateway;
import co.condorsal.reembolsos.domain.model.exception.CampoInvalidoException;
import co.condorsal.reembolsos.domain.model.exception.RecursoNoEncontradoException;
import co.condorsal.reembolsos.domain.model.poliza.AnioPoliza;
import co.condorsal.reembolsos.domain.model.poliza.Poliza;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;

/** Consulta de acumulados del año póliza que contiene la fecha. Lectura sin bloqueo; no crea filas. */
@RequiredArgsConstructor
public class AcumuladoUseCase {

    static final String RECURSO = "Acumulado";
    static final String RECURSO_ASEGURADO = "Asegurado";

    private final AseguradoGateway aseguradoGateway;
    private final AcumuladoGateway acumuladoGateway;
    private final Clock clock;

    public Mono<ResumenAcumulado> consultarAcumulados(String aseguradoId, LocalDate fecha) {
        LocalDate fechaConsulta = fecha != null ? fecha : LocalDate.now(clock);
        return aseguradoGateway.consultarAsegurado(aseguradoId)
                .switchIfEmpty(Mono.error(() -> new RecursoNoEncontradoException(RECURSO_ASEGURADO, aseguradoId)))
                .flatMap(asegurado -> resumir(asegurado, fechaConsulta));
    }

    private Mono<ResumenAcumulado> resumir(Asegurado asegurado, LocalDate fecha) {
        Poliza poliza = asegurado.getPoliza();
        if (!poliza.cubre(fecha)) {/** ¿La no fecha está entre inicio_vigencia y fin_vigencia? si es así error 400*/
            return Mono.error(new CampoInvalidoException(RECURSO, Map.of("fecha", "fuera de la vigencia de la póliza")));
        }
        AnioPoliza anio = poliza.anioPolizaDe(fecha);/** Calcula el periodo de 12 meses donde cae la fecha*/
        Mono<Long> deducible = acumuladoGateway.consultarDeducible(ClaveDeducible.de(poliza, asegurado.getId()), anio.desde())
                .map(AcumuladoDeducible::deducibleConsumido)
                .defaultIfEmpty(0L);/**si no regresa fila utiliza 0L*/
        Mono<Long> reembolsado = acumuladoGateway.consultarAcumuladoAsegurado(asegurado.getId(), anio.desde())
                .map(AcumuladoAsegurado::reembolsado)
                .defaultIfEmpty(0L);/**si no regresa fila utiliza 0L*/
        return Mono.zip(deducible, reembolsado)
                .map(t -> ResumenAcumulado.builder()
                        .aseguradoId(asegurado.getId())
                        .anioPolizaDesde(anio.desde())
                        .anioPolizaHasta(anio.hasta())
                        .deducibleAnual(poliza.getDeducibleAnual())
                        .deducibleConsumido(t.getT1())
                        .reembolsadoAnio(t.getT2())
                        .topeAnual(poliza.getTopeAnualAsegurado())
                        .saldoTope(Math.max(0, poliza.getTopeAnualAsegurado() - t.getT2()))
                        .build());
    }
}
