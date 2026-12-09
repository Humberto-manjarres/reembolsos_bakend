package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.acumulado_r2dbc;

import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoAsegurado;
import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.ClaveDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.gateway.AcumuladoGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.LocalDate;

/**
 * SQL de acumulados. Los métodos bloquear* deben ejecutarse dentro de TransaccionGateway:
 * INSERT ... ON CONFLICT DO NOTHING asegura la fila y SELECT ... FOR UPDATE la bloquea hasta el commit.
 */
@Repository
@RequiredArgsConstructor
public class AcumuladoAdapter implements AcumuladoGateway {

    static final String SQL_CREAR_DEDUCIBLE = """
            INSERT INTO acumulado_deducible (ambito, ambito_id, anio_poliza_desde)
            VALUES (:ambito, :ambitoId, :desde) ON CONFLICT DO NOTHING""";
    static final String SQL_LEER_DEDUCIBLE = """
            SELECT deducible_consumido FROM acumulado_deducible
             WHERE ambito = :ambito AND ambito_id = :ambitoId AND anio_poliza_desde = :desde""";
    static final String SQL_BLOQUEAR_DEDUCIBLE = SQL_LEER_DEDUCIBLE + " FOR UPDATE";
    static final String SQL_SUMAR_DEDUCIBLE = """
            UPDATE acumulado_deducible
               SET deducible_consumido = deducible_consumido + :aplicado, actualizado_en = now()
             WHERE ambito = :ambito AND ambito_id = :ambitoId AND anio_poliza_desde = :desde
               AND deducible_consumido + :aplicado <= :deducibleAnual""";

    static final String SQL_CREAR_ASEGURADO = """
            INSERT INTO acumulado_asegurado (asegurado_id, anio_poliza_desde)
            VALUES (:aseguradoId, :desde) ON CONFLICT DO NOTHING""";
    static final String SQL_LEER_ASEGURADO = """
            SELECT reembolsado FROM acumulado_asegurado
             WHERE asegurado_id = :aseguradoId AND anio_poliza_desde = :desde""";
    static final String SQL_BLOQUEAR_ASEGURADO = SQL_LEER_ASEGURADO + " FOR UPDATE";
    static final String SQL_SUMAR_REEMBOLSADO = """
            UPDATE acumulado_asegurado
               SET reembolsado = reembolsado + :valor, actualizado_en = now()
             WHERE asegurado_id = :aseguradoId AND anio_poliza_desde = :desde
               AND reembolsado + :valor <= :topeAnual""";

    private final DatabaseClient databaseClient;

    @Override
    public Mono<AcumuladoDeducible> bloquearDeducible(ClaveDeducible clave, LocalDate anioPolizaDesde) {
        return conClave(databaseClient.sql(SQL_CREAR_DEDUCIBLE), clave, anioPolizaDesde)
                .fetch().rowsUpdated()
                .then(Mono.defer(() -> leerDeducible(SQL_BLOQUEAR_DEDUCIBLE, clave, anioPolizaDesde)));
    }

    @Override
    public Mono<AcumuladoAsegurado> bloquearAcumuladoAsegurado(String aseguradoId, LocalDate anioPolizaDesde) {
        return databaseClient.sql(SQL_CREAR_ASEGURADO)
                .bind("aseguradoId", aseguradoId)
                .bind("desde", anioPolizaDesde)
                .fetch().rowsUpdated()
                .then(Mono.defer(() -> leerAsegurado(SQL_BLOQUEAR_ASEGURADO, aseguradoId, anioPolizaDesde)));
    }

    @Override
    public Mono<Void> sumarDeducible(AcumuladoDeducible acumulado, long aplicado, long deducibleAnual) {
        return conClave(databaseClient.sql(SQL_SUMAR_DEDUCIBLE), acumulado.clave(), acumulado.anioPolizaDesde())
                .bind("aplicado", aplicado)
                .bind("deducibleAnual", deducibleAnual)
                .fetch().rowsUpdated()
                .flatMap(filas -> verificarActualizacion(filas, "acumulado_deducible"));
    }

    @Override
    public Mono<Void> sumarReembolsado(AcumuladoAsegurado acumulado, long valor, long topeAnual) {
        return databaseClient.sql(SQL_SUMAR_REEMBOLSADO)
                .bind("aseguradoId", acumulado.aseguradoId())
                .bind("desde", acumulado.anioPolizaDesde())
                .bind("valor", valor)
                .bind("topeAnual", topeAnual)
                .fetch().rowsUpdated()
                .flatMap(filas -> verificarActualizacion(filas, "acumulado_asegurado"));
    }

    @Override
    public Mono<AcumuladoDeducible> consultarDeducible(ClaveDeducible clave, LocalDate anioPolizaDesde) {
        return leerDeducible(SQL_LEER_DEDUCIBLE, clave, anioPolizaDesde);
    }

    @Override
    public Mono<AcumuladoAsegurado> consultarAcumuladoAsegurado(String aseguradoId, LocalDate anioPolizaDesde) {
        return leerAsegurado(SQL_LEER_ASEGURADO, aseguradoId, anioPolizaDesde);
    }

    private Mono<AcumuladoDeducible> leerDeducible(String sql, ClaveDeducible clave, LocalDate desde) {
        return conClave(databaseClient.sql(sql), clave, desde)
                .map(row -> new AcumuladoDeducible(clave, desde, row.get("deducible_consumido", Long.class)))
                .one();
    }

    private Mono<AcumuladoAsegurado> leerAsegurado(String sql, String aseguradoId, LocalDate desde) {
        return databaseClient.sql(sql)
                .bind("aseguradoId", aseguradoId)
                .bind("desde", desde)
                .map(row -> new AcumuladoAsegurado(aseguradoId, desde, row.get("reembolsado", Long.class)))
                .one();
    }

    private static DatabaseClient.GenericExecuteSpec conClave(DatabaseClient.GenericExecuteSpec spec,
                                                              ClaveDeducible clave, LocalDate desde) {
        return spec.bind("ambito", clave.ambito().name())
                .bind("ambitoId", clave.ambitoId())
                .bind("desde", desde);
    }

    /** 0 filas = la guarda defensiva detectó que se superaría el deducible o el tope: se aborta la transacción. */
    static Mono<Void> verificarActualizacion(Long filas, String tabla) {
        return filas != null && filas == 1
                ? Mono.empty()
                : Mono.error(new IllegalStateException("No se actualizó " + tabla + ": guarda de saldo violada"));
    }
}
