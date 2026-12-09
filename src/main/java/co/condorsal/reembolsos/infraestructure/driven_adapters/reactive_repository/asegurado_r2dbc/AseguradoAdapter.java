package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.asegurado_r2dbc;

import co.condorsal.reembolsos.domain.model.asegurado.Asegurado;
import co.condorsal.reembolsos.domain.model.asegurado.EstadoAsegurado;
import co.condorsal.reembolsos.domain.model.asegurado.gateway.AseguradoGateway;
import co.condorsal.reembolsos.domain.model.poliza.Poliza;
import co.condorsal.reembolsos.domain.model.poliza.TipoPoliza;
import io.r2dbc.spi.Readable;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.LocalDate;

/** Lee el asegurado con su póliza en una sola consulta por PK. No lee documento ni cuenta. */
@Repository
@RequiredArgsConstructor
public class AseguradoAdapter implements AseguradoGateway {

    static final String SQL_ASEGURADO = """
            SELECT a.id, a.estado, p.id AS poliza_id, p.tipo, p.inicio_vigencia, p.fin_vigencia,
                   p.porcentaje_reembolso, p.deducible_anual, p.tope_anual_asegurado
              FROM asegurado a
              JOIN poliza p ON p.id = a.poliza_id
             WHERE a.id = :id""";

    private final DatabaseClient databaseClient;

    @Override
    public Mono<Asegurado> consultarAsegurado(String aseguradoId) {
        return databaseClient.sql(SQL_ASEGURADO)
                .bind("id", aseguradoId)
                .map(AseguradoAdapter::aAsegurado)
                .one();
    }

    static Asegurado aAsegurado(Readable row) {
        Poliza poliza = Poliza.builder()
                .id(row.get("poliza_id", String.class))
                .tipo(TipoPoliza.valueOf(row.get("tipo", String.class)))
                .inicioVigencia(row.get("inicio_vigencia", LocalDate.class))
                .finVigencia(row.get("fin_vigencia", LocalDate.class))
                .porcentajeReembolso(row.get("porcentaje_reembolso", Integer.class))
                .deducibleAnual(row.get("deducible_anual", Long.class))
                .topeAnualAsegurado(row.get("tope_anual_asegurado", Long.class))
                .build();
        return Asegurado.builder()
                .id(row.get("id", String.class))
                .estado(EstadoAsegurado.valueOf(row.get("estado", String.class)))
                .poliza(poliza)
                .build();
    }
}
