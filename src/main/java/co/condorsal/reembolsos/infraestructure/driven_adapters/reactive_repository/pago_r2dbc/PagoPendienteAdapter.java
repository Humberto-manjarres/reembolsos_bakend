package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.pago_r2dbc;

import co.condorsal.reembolsos.domain.model.pago.EstadoEnvio;
import co.condorsal.reembolsos.domain.model.pago.PagoPendiente;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoPendienteGateway;
import io.r2dbc.spi.Readable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Outbox hacia el SPT. Las actualizaciones posteriores al envío solo tocan filas aún PENDIENTE/VERIFICAR:
 * si otra instancia ya la confirmó (lease vencido), no se retrocede su estado.
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class PagoPendienteAdapter implements PagoPendienteGateway {

    static final int MAX_ERROR = 200;

    static final String SQL_REGISTRAR = """
            INSERT INTO pago_pendiente (reembolso_id, asegurado_id, referencia_cliente, valor, concepto, estado)
            VALUES (:reembolsoId, :aseguradoId, :referenciaCliente, :valor, :concepto, 'PENDIENTE')""";

    /** Una sola sentencia atómica: en cada segundo solo una instancia gana el cupo. */
    static final String SQL_RESERVAR_CUPO = """
            UPDATE control_envio_spt SET ventana_desde = now()
             WHERE id = 1 AND ventana_desde <= now() - INTERVAL '1 second'""";

    /** SKIP LOCKED reparte filas entre instancias; el lease las aparta mientras se envían (fuera de la transacción). */
    static final String SQL_RECLAMAR = """
            WITH candidatos AS (
                SELECT id FROM pago_pendiente
                 WHERE estado IN ('PENDIENTE', 'VERIFICAR') AND proximo_intento_en <= now()
                 ORDER BY proximo_intento_en
                 LIMIT :cupo
                   FOR UPDATE SKIP LOCKED)
            UPDATE pago_pendiente p
               SET proximo_intento_en = now() + CAST(:leaseSegundos AS INTEGER) * INTERVAL '1 second',
                   actualizado_en = now()
              FROM candidatos c
             WHERE p.id = c.id
            RETURNING p.id, p.reembolso_id, p.asegurado_id, p.referencia_cliente, p.valor, p.concepto,
                      p.estado, p.intentos""";

    static final String SQL_MARCAR_ENVIADA = """
            UPDATE pago_pendiente
               SET estado = 'ENVIADA', orden_id = :ordenId, ultimo_error = NULL, actualizado_en = now()
             WHERE id = :id AND estado IN ('PENDIENTE', 'VERIFICAR')""";

    static final String SQL_REPROGRAMAR = """
            UPDATE pago_pendiente
               SET estado = :estado, proximo_intento_en = :proximo, intentos = :intentos,
                   ultimo_error = :error, actualizado_en = now()
             WHERE id = :id AND estado IN ('PENDIENTE', 'VERIFICAR')""";

    static final String SQL_MARCAR_FALLIDA = """
            UPDATE pago_pendiente
               SET estado = 'FALLIDA', intentos = :intentos, ultimo_error = :error, actualizado_en = now()
             WHERE id = :id AND estado IN ('PENDIENTE', 'VERIFICAR')""";

    private final DatabaseClient databaseClient;

    @Override
    public Mono<Void> registrarPagoPendiente(PagoPendiente pago) {
        return databaseClient.sql(SQL_REGISTRAR)
                .bind("reembolsoId", pago.reembolsoId())
                .bind("aseguradoId", pago.aseguradoId())
                .bind("referenciaCliente", pago.referenciaCliente())
                .bind("valor", pago.valor())
                .bind("concepto", pago.concepto())
                .fetch().rowsUpdated()
                .then();
    }

    @Override
    public Mono<Boolean> reservarCupoEnvio() {
        return databaseClient.sql(SQL_RESERVAR_CUPO)
                .fetch().rowsUpdated()
                .map(filas -> filas > 0);
    }

    @Override
    public Flux<PagoPendiente> reclamarPendientes(int cupo, Duration lease) {
        return databaseClient.sql(SQL_RECLAMAR)
                .bind("cupo", cupo)
                .bind("leaseSegundos", (int) lease.toSeconds())
                .map(PagoPendienteAdapter::aPagoPendiente)
                .all();
    }

    @Override
    public Mono<Void> marcarEnviada(PagoPendiente pago, String ordenId) {
        return databaseClient.sql(SQL_MARCAR_ENVIADA)
                .bind("ordenId", ordenId)
                .bind("id", pago.id())
                .fetch().rowsUpdated()
                .doOnNext(filas -> log.info("Pago del reembolso {} ENVIADA con orden {}", pago.reembolsoId(), ordenId))
                .then();
    }

    @Override
    public Mono<Void> reprogramar(PagoPendiente pago, EstadoEnvio estado, Instant proximoIntento, int intentos,
                                  String error) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(SQL_REPROGRAMAR)
                .bind("estado", estado.name())
                .bind("proximo", OffsetDateTime.ofInstant(proximoIntento, ZoneOffset.UTC))
                .bind("intentos", intentos)
                .bind("id", pago.id());
        spec = error == null ? spec.bindNull("error", String.class) : spec.bind("error", recortar(error));
        return spec.fetch().rowsUpdated()
                .doOnNext(filas -> log.warn("Pago del reembolso {} reprogramado: estado={}, intentos={}, proximo={}, causa={}",
                        pago.reembolsoId(), estado, intentos, proximoIntento, error))
                .then();
    }

    @Override
    public Mono<Void> marcarFallida(PagoPendiente pago, int intentos, String error) {
        return databaseClient.sql(SQL_MARCAR_FALLIDA)
                .bind("intentos", intentos)
                .bind("error", recortar(error == null ? "sin detalle" : error))
                .bind("id", pago.id())
                .fetch().rowsUpdated()
                .doOnNext(filas -> log.error("Pago del reembolso {} FALLIDA tras {} intentos (requiere reproceso manual): {}",
                        pago.reembolsoId(), intentos, error))
                .then();
    }

    static PagoPendiente aPagoPendiente(Readable row) {
        return new PagoPendiente(
                row.get("id", Long.class),
                row.get("reembolso_id", String.class),
                row.get("asegurado_id", String.class),
                row.get("referencia_cliente", String.class),
                row.get("valor", Long.class),
                row.get("concepto", String.class),
                EstadoEnvio.valueOf(row.get("estado", String.class)),
                row.get("intentos", Integer.class));
    }

    static String recortar(String texto) {
        return texto.length() <= MAX_ERROR ? texto : texto.substring(0, MAX_ERROR);
    }
}
