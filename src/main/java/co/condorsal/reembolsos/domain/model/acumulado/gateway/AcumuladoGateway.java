package co.condorsal.reembolsos.domain.model.acumulado.gateway;

import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoAsegurado;
import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.ClaveDeducible;
import reactor.core.publisher.Mono;

import java.time.LocalDate;

public interface AcumuladoGateway {
    /** Crea la fila si no existe y la bloquea hasta el fin de la transacción. Nunca vacío. */
    Mono<AcumuladoDeducible> bloquearDeducible(ClaveDeducible clave, LocalDate anioPolizaDesde);

    /** Crea la fila si no existe y la bloquea. Llamar siempre después de bloquearDeducible. Nunca vacío. */
    Mono<AcumuladoAsegurado> bloquearAcumuladoAsegurado(String aseguradoId, LocalDate anioPolizaDesde);

    Mono<Void> sumarDeducible(AcumuladoDeducible acumulado, long aplicado, long deducibleAnual);

    Mono<Void> sumarReembolsado(AcumuladoAsegurado acumulado, long valor, long topeAnual);

    /** Lectura sin bloqueo; vacío si no hay consumo. */
    Mono<AcumuladoDeducible> consultarDeducible(ClaveDeducible clave, LocalDate anioPolizaDesde);

    /** Lectura sin bloqueo; vacío si no hay consumo. */
    Mono<AcumuladoAsegurado> consultarAcumuladoAsegurado(String aseguradoId, LocalDate anioPolizaDesde);
}
