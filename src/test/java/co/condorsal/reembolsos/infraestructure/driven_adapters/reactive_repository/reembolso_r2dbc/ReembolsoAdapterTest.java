package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.reembolso_r2dbc;

import co.condorsal.reembolsos.domain.model.exception.RestriccionUnicaException;
import co.condorsal.reembolsos.domain.model.reembolso.EstadoPago;
import co.condorsal.reembolsos.domain.model.reembolso.EstadoReembolso;
import co.condorsal.reembolsos.domain.model.reembolso.Reembolso;
import co.condorsal.reembolsos.domain.model.reembolso.TipoGasto;
import io.r2dbc.spi.R2dbcDataIntegrityViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReembolsoAdapterTest {

    private static final UUID CLAVE = UUID.fromString("3f1c2a4e-8b7d-4c21-9e5f-0a1b2c3d4e5f");

    @Mock private R2dbcEntityTemplate template;
    @Mock private DatabaseClient databaseClient;
    @Mock private ReembolsoRepository repository;
    private ReembolsoAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new ReembolsoAdapter(template, databaseClient, repository,
                Mappers.getMapper(ReembolsoTransformerRepository.class));
    }

    private static Reembolso reembolso() {
        return Reembolso.builder().id("RB-0009").aseguradoId("ASE-03").fechaAtencion(LocalDate.parse("2026-11-10"))
                .fechaSolicitud(LocalDate.parse("2026-11-20")).tipoGasto(TipoGasto.EXAMEN).numeroFactura("FE-1")
                .nitEmisor("900123456").valorFactura(200_000L).diagnosticoCie10("F321")
                .anioPolizaDesde(LocalDate.parse("2026-08-01")).valorDeducible(50_000L).valorReembolsado(120_000L)
                .estado(EstadoReembolso.APROBADO).estadoPago(EstadoPago.PENDIENTE)
                .claveIdempotencia(CLAVE).hashSolicitud("a".repeat(64)).build();
    }

    @Test
    void registrarInsertaLaEntidadConEnumsComoTextoYDevuelveElDominio() {
        when(template.insert(any(ReembolsoEntity.class))).thenAnswer(inv -> Mono.just(inv.getArgument(0)));

        StepVerifier.create(adapter.registrarReembolso(reembolso()))
                .expectNext(reembolso())
                .verifyComplete();

        ArgumentCaptor<ReembolsoEntity> captor = ArgumentCaptor.forClass(ReembolsoEntity.class);
        verify(template).insert(captor.capture());
        assertThat(captor.getValue().getEstado()).isEqualTo("APROBADO");
        assertThat(captor.getValue().getTipoGasto()).isEqualTo("EXAMEN");
        assertThat(captor.getValue().getClaveIdempotencia()).isEqualTo(CLAVE);
        assertThat(captor.getValue().toString()).doesNotContain("F321");
    }

    @Test
    void violacionDeIndiceUnicoSeTraduceARestriccionUnica() {
        when(template.insert(any(ReembolsoEntity.class)))
                .thenReturn(Mono.error(new DuplicateKeyException("ux_reembolso_clave_idempotencia")));

        StepVerifier.create(adapter.registrarReembolso(reembolso()))
                .expectError(RestriccionUnicaException.class)
                .verify();
    }

    @Test
    void violacionUnicaSinTraducirPorSqlState23505TambienSeTraduce() {
        when(template.insert(any(ReembolsoEntity.class))).thenReturn(Mono.error(new DataIntegrityViolationException(
                "insert", new R2dbcDataIntegrityViolationException("duplicate key", "23505"))));

        StepVerifier.create(adapter.registrarReembolso(reembolso()))
                .expectError(RestriccionUnicaException.class)
                .verify();
    }

    @Test
    void otraViolacionDeIntegridadNoSeConfundeConDuplicado() {
        DataIntegrityViolationException checkViolado = new DataIntegrityViolationException(
                "check", new R2dbcDataIntegrityViolationException("check violation", "23514"));
        when(template.insert(any(ReembolsoEntity.class))).thenReturn(Mono.error(checkViolado));

        StepVerifier.create(adapter.registrarReembolso(reembolso()))
                .expectErrorMatches(e -> e == checkViolado)
                .verify();
    }

    @Test
    void consultarPorClaveMapeaAlDominio() {
        ReembolsoEntity entity = Mappers.getMapper(ReembolsoTransformerRepository.class).toEntity(reembolso());
        when(repository.findByClaveIdempotencia(CLAVE)).thenReturn(Mono.just(entity));

        StepVerifier.create(adapter.consultarPorClaveIdempotencia(CLAVE)).expectNext(reembolso()).verifyComplete();
    }

    @Test
    void consultarInexistenteDevuelveVacio() {
        when(repository.findById("RB-9999")).thenReturn(Mono.empty());

        StepVerifier.create(adapter.consultarReembolso("RB-9999")).verifyComplete();
    }
}
