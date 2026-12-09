package co.condorsal.reembolsos.domain.usecase.reembolso;

import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoAsegurado;
import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.AmbitoDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.ClaveDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.gateway.AcumuladoGateway;
import co.condorsal.reembolsos.domain.model.asegurado.Asegurado;
import co.condorsal.reembolsos.domain.model.asegurado.EstadoAsegurado;
import co.condorsal.reembolsos.domain.model.asegurado.gateway.AseguradoGateway;
import co.condorsal.reembolsos.domain.model.exception.CampoInvalidoException;
import co.condorsal.reembolsos.domain.model.exception.CampoObligatorioException;
import co.condorsal.reembolsos.domain.model.exception.ClaveIdempotenciaReutilizadaException;
import co.condorsal.reembolsos.domain.model.exception.RecursoDuplicadoException;
import co.condorsal.reembolsos.domain.model.exception.RecursoNoEncontradoException;
import co.condorsal.reembolsos.domain.model.exception.RestriccionUnicaException;
import co.condorsal.reembolsos.domain.model.pago.PagoPendiente;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoPendienteGateway;
import co.condorsal.reembolsos.domain.model.poliza.Poliza;
import co.condorsal.reembolsos.domain.model.poliza.TipoPoliza;
import co.condorsal.reembolsos.domain.model.reembolso.EstadoPago;
import co.condorsal.reembolsos.domain.model.reembolso.EstadoReembolso;
import co.condorsal.reembolsos.domain.model.reembolso.MotivoRechazo;
import co.condorsal.reembolsos.domain.model.reembolso.Reembolso;
import co.condorsal.reembolsos.domain.model.reembolso.TipoGasto;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.ReembolsoGateway;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.TransaccionGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Una prueba por regla, con los casos de la semilla del enunciado (§4.1). */
@ExtendWith(MockitoExtension.class)
class ReembolsoUseCaseTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final String CLAVE = "3f1c2a4e-8b7d-4c21-9e5f-0a1b2c3d4e5f";
    private static final UUID CLAVE_UUID = UUID.fromString(CLAVE);

    private static final Poliza POL_101 = new Poliza("POL-101", TipoPoliza.FAMILIAR,
            LocalDate.parse("2024-08-01"), LocalDate.parse("2027-07-31"), 80, 400_000, 20_000_000);
    private static final Poliza POL_102 = new Poliza("POL-102", TipoPoliza.FAMILIAR,
            LocalDate.parse("2025-02-15"), LocalDate.parse("2027-02-14"), 70, 600_000, 12_000_000);
    private static final Poliza POL_103 = new Poliza("POL-103", TipoPoliza.FAMILIAR,
            LocalDate.parse("2023-05-01"), LocalDate.parse("2026-04-30"), 80, 400_000, 20_000_000);
    private static final Poliza POL_900 = new Poliza("POL-900", TipoPoliza.COLECTIVA,
            LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31"), 90, 250_000, 8_000_000);

    @Mock private ReembolsoGateway reembolsoGateway;
    @Mock private AseguradoGateway aseguradoGateway;
    @Mock private AcumuladoGateway acumuladoGateway;
    @Mock private PagoPendienteGateway pagoPendienteGateway;
    @Mock private TransaccionGateway transaccionGateway;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void gatewaysPorDefecto() {
        lenient().when(transaccionGateway.enTransaccion(any()))
                .thenAnswer(inv -> ((Supplier<Mono<?>>) inv.getArgument(0)).get());
        lenient().when(reembolsoGateway.siguienteId()).thenReturn(Mono.just("RB-0009"));
        lenient().when(reembolsoGateway.registrarReembolso(any()))
                .thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        lenient().when(acumuladoGateway.sumarDeducible(any(), anyLong(), anyLong())).thenReturn(Mono.empty());
        lenient().when(acumuladoGateway.sumarReembolsado(any(), anyLong(), anyLong())).thenReturn(Mono.empty());
        lenient().when(pagoPendienteGateway.registrarPagoPendiente(any())).thenReturn(Mono.empty());
    }

    private ReembolsoUseCase useCase(String hoy) {
        Clock clock = Clock.fixed(LocalDate.parse(hoy).atTime(10, 0).atZone(BOGOTA).toInstant(), BOGOTA);
        return new ReembolsoUseCase(reembolsoGateway, aseguradoGateway, acumuladoGateway, pagoPendienteGateway,
                transaccionGateway, clock);
    }

    private static Reembolso solicitud(String aseguradoId, String fechaAtencion, long valorFactura) {
        return Reembolso.builder()
                .aseguradoId(aseguradoId)
                .fechaAtencion(LocalDate.parse(fechaAtencion))
                .tipoGasto(TipoGasto.CONSULTA)
                .numeroFactura("FE-1")
                .nitEmisor("900123456")
                .valorFactura(valorFactura)
                .diagnosticoCie10("F321")
                .build();
    }

    private void asegurado(String id, EstadoAsegurado estado, Poliza poliza) {
        when(aseguradoGateway.consultarAsegurado(id)).thenReturn(Mono.just(new Asegurado(id, estado, poliza)));
        lenient().when(reembolsoGateway.consultarPorClaveIdempotencia(CLAVE_UUID)).thenReturn(Mono.empty());
    }

    private void acumulados(ClaveDeducible clave, String desde, long deducibleConsumido, String aseguradoId,
                            long reembolsado) {
        LocalDate anio = LocalDate.parse(desde);
        when(acumuladoGateway.bloquearDeducible(clave, anio))
                .thenReturn(Mono.just(new AcumuladoDeducible(clave, anio, deducibleConsumido)));
        when(acumuladoGateway.bloquearAcumuladoAsegurado(aseguradoId, anio))
                .thenReturn(Mono.just(new AcumuladoAsegurado(aseguradoId, anio, reembolsado)));
    }

    private static ClaveDeducible dePoliza(String id) {
        return new ClaveDeducible(AmbitoDeducible.POLIZA, id);
    }

    private static ClaveDeducible deAsegurado(String id) {
        return new ClaveDeducible(AmbitoDeducible.ASEGURADO, id);
    }

    // ---------- Reglas de rechazo ----------

    @Test
    void aseguradoRetiradoSeRechazaSinTocarAcumulados() {
        asegurado("ASE-05", EstadoAsegurado.RETIRADO, POL_102);

        StepVerifier.create(useCase("2026-02-02").crearReembolso(solicitud("ASE-05", "2026-01-20", 150_000), CLAVE))
                .assertNext(r -> {
                    assertThat(r.getEstado()).isEqualTo(EstadoReembolso.RECHAZADO);
                    assertThat(r.getMotivoRechazo()).isEqualTo(MotivoRechazo.ASEGURADO_NO_ACTIVO);
                    assertThat(r.getValorDeducible()).isZero();
                    assertThat(r.getValorReembolsado()).isZero();
                    assertThat(r.getEstadoPago()).isEqualTo(EstadoPago.NO_APLICA);
                    assertThat(r.getAnioPolizaDesde()).isNull();
                })
                .verifyComplete();
        verifyNoInteractions(acumuladoGateway, pagoPendienteGateway, transaccionGateway);
    }

    @Test
    void atencionDespuesDelFinDeVigenciaSeRechaza() {
        asegurado("ASE-06", EstadoAsegurado.ACTIVO, POL_103);

        StepVerifier.create(useCase("2026-06-01").crearReembolso(solicitud("ASE-06", "2026-05-15", 100_000), CLAVE))
                .assertNext(r -> assertThat(r.getMotivoRechazo()).isEqualTo(MotivoRechazo.FUERA_DE_VIGENCIA))
                .verifyComplete();
        verifyNoInteractions(acumuladoGateway, pagoPendienteGateway, transaccionGateway);
    }

    @Test
    void vigenciaIncluyeElUltimoDiaAunqueSeSoliciteDespues() {
        asegurado("ASE-06", EstadoAsegurado.ACTIVO, POL_103);
        acumulados(dePoliza("POL-103"), "2025-05-01", 400_000, "ASE-06", 0);

        StepVerifier.create(useCase("2026-06-15").crearReembolso(solicitud("ASE-06", "2026-04-30", 100_000), CLAVE))
                .assertNext(r -> {
                    assertThat(r.getEstado()).isEqualTo(EstadoReembolso.APROBADO);
                    assertThat(r.getAnioPolizaDesde()).isEqualTo(LocalDate.parse("2025-05-01"));
                    assertThat(r.getValorReembolsado()).isEqualTo(80_000);
                })
                .verifyComplete();
    }

    @Test
    void solicitudFueraDePlazoSeRechazaComoRB0004() {
        asegurado("ASE-02", EstadoAsegurado.ACTIVO, POL_101);

        StepVerifier.create(useCase("2026-10-05").crearReembolso(solicitud("ASE-02", "2026-06-01", 90_000), CLAVE))
                .assertNext(r -> {
                    assertThat(r.getEstado()).isEqualTo(EstadoReembolso.RECHAZADO);
                    assertThat(r.getMotivoRechazo()).isEqualTo(MotivoRechazo.FUERA_DE_PLAZO);
                    assertThat(r.getFechaSolicitud()).isEqualTo(LocalDate.parse("2026-10-05"));
                })
                .verifyComplete();
        verifyNoInteractions(acumuladoGateway, pagoPendienteGateway, transaccionGateway);
    }

    @Test
    void elDia90SeAcepta() {
        asegurado("ASE-01", EstadoAsegurado.ACTIVO, POL_101);
        acumulados(dePoliza("POL-101"), "2025-08-01", 400_000, "ASE-01", 0);

        // 2026-04-01 + 90 días = 2026-06-30
        StepVerifier.create(useCase("2026-06-30").crearReembolso(solicitud("ASE-01", "2026-04-01", 100_000), CLAVE))
                .assertNext(r -> assertThat(r.getEstado()).isEqualTo(EstadoReembolso.APROBADO))
                .verifyComplete();
    }

    @Test
    void elDia91SeRechaza() {
        asegurado("ASE-01", EstadoAsegurado.ACTIVO, POL_101);

        StepVerifier.create(useCase("2026-07-01").crearReembolso(solicitud("ASE-01", "2026-04-01", 100_000), CLAVE))
                .assertNext(r -> assertThat(r.getMotivoRechazo()).isEqualTo(MotivoRechazo.FUERA_DE_PLAZO))
                .verifyComplete();
        verifyNoInteractions(acumuladoGateway);
    }

    // ---------- Cálculo con acumulados ----------

    @Test
    void deducibleParcialYPorcentajeComoRB0001() {
        asegurado("ASE-01", EstadoAsegurado.ACTIVO, POL_101);
        acumulados(dePoliza("POL-101"), "2025-08-01", 280_000, "ASE-01", 0);

        StepVerifier.create(useCase("2026-07-22").crearReembolso(solicitud("ASE-01", "2026-07-10", 320_000), CLAVE))
                .assertNext(r -> {
                    assertThat(r.getId()).isEqualTo("RB-0009");
                    assertThat(r.getValorDeducible()).isEqualTo(120_000);
                    assertThat(r.getValorReembolsado()).isEqualTo(160_000);
                    assertThat(r.getEstadoPago()).isEqualTo(EstadoPago.PENDIENTE);
                })
                .verifyComplete();
        verify(acumuladoGateway).sumarDeducible(any(), eq(120_000L), eq(400_000L));
        verify(acumuladoGateway).sumarReembolsado(any(), eq(160_000L), eq(20_000_000L));
        verify(pagoPendienteGateway).registrarPagoPendiente(
                new PagoPendiente("RB-0009", "ASE-01", "RB0009", 160_000, "Reembolso RB0009"));
    }

    @Test
    void deducibleCubreTodaLaFacturaComoRB0002SinPago() {
        asegurado("ASE-01", EstadoAsegurado.ACTIVO, POL_101);
        acumulados(dePoliza("POL-101"), "2026-08-01", 0, "ASE-01", 0);

        StepVerifier.create(useCase("2026-08-25").crearReembolso(solicitud("ASE-01", "2026-08-20", 250_000), CLAVE))
                .assertNext(r -> {
                    assertThat(r.getEstado()).isEqualTo(EstadoReembolso.APROBADO);
                    assertThat(r.getValorDeducible()).isEqualTo(250_000);
                    assertThat(r.getValorReembolsado()).isZero();
                    assertThat(r.getEstadoPago()).isEqualTo(EstadoPago.NO_APLICA);
                })
                .verifyComplete();
        verify(acumuladoGateway).sumarDeducible(any(), eq(250_000L), eq(400_000L));
        verifyNoInteractions(pagoPendienteGateway);
    }

    @Test
    void familiarConsumeElDeducibleCompartidoDeLaPoliza() {
        // RB-0002 (250.000 de ASE-01) + RB-0003 (100.000 de ASE-02) ya consumieron 350.000 de POL-101
        asegurado("ASE-03", EstadoAsegurado.ACTIVO, POL_101);
        acumulados(dePoliza("POL-101"), "2026-08-01", 350_000, "ASE-03", 0);

        StepVerifier.create(useCase("2026-11-20").crearReembolso(solicitud("ASE-03", "2026-11-10", 200_000), CLAVE))
                .assertNext(r -> {
                    assertThat(r.getValorDeducible()).isEqualTo(50_000);
                    assertThat(r.getValorReembolsado()).isEqualTo(120_000);
                })
                .verifyComplete();
    }

    @Test
    void regresionINC8830ColectivaDescuentaElDeducibleDelEmpleadoNoDeLaPoliza() {
        // 2.9.0 cargó el deducible a la póliza: ASE-07 ya había consumido 250.000 de POL-900 y a la empleada
        // se le pagó 180.000 x 90 % = 162.000. Por asegurado, ASE-08 aún tiene todo su deducible: debe dar 0.
        asegurado("ASE-08", EstadoAsegurado.ACTIVO, POL_900);
        LocalDate anio = LocalDate.parse("2026-01-01");
        lenient().when(acumuladoGateway.bloquearDeducible(dePoliza("POL-900"), anio))
                .thenReturn(Mono.just(new AcumuladoDeducible(dePoliza("POL-900"), anio, 250_000)));
        acumulados(deAsegurado("ASE-08"), "2026-01-01", 0, "ASE-08", 0);

        StepVerifier.create(useCase("2026-11-02").crearReembolso(solicitud("ASE-08", "2026-10-28", 180_000), CLAVE))
                .assertNext(r -> {
                    assertThat(r.getValorDeducible()).isEqualTo(180_000);
                    assertThat(r.getValorReembolsado()).isZero().isNotEqualTo(162_000L);
                    assertThat(r.getEstadoPago()).isEqualTo(EstadoPago.NO_APLICA);
                })
                .verifyComplete();
        verify(acumuladoGateway, never()).bloquearDeducible(dePoliza("POL-900"), anio);
        verifyNoInteractions(pagoPendienteGateway);
    }

    @Test
    void colectivaAl90PorCientoComoRB0007() {
        asegurado("ASE-07", EstadoAsegurado.ACTIVO, POL_900);
        acumulados(deAsegurado("ASE-07"), "2026-01-01", 0, "ASE-07", 0);

        StepVerifier.create(useCase("2026-05-19").crearReembolso(solicitud("ASE-07", "2026-05-11", 400_000), CLAVE))
                .assertNext(r -> {
                    assertThat(r.getValorDeducible()).isEqualTo(250_000);
                    assertThat(r.getValorReembolsado()).isEqualTo(135_000);
                })
                .verifyComplete();
    }

    @Test
    void rb0005AplicaDeducibleYPorcentaje() {
        asegurado("ASE-04", EstadoAsegurado.ACTIVO, POL_102);
        acumulados(dePoliza("POL-102"), "2026-02-15", 0, "ASE-04", 0);

        StepVerifier.create(useCase("2026-03-20").crearReembolso(solicitud("ASE-04", "2026-03-03", 17_600_000), CLAVE))
                .assertNext(r -> {
                    assertThat(r.getValorDeducible()).isEqualTo(600_000);
                    assertThat(r.getValorReembolsado()).isEqualTo(11_900_000);
                })
                .verifyComplete();
    }

    @Test
    void elReembolsoSeLimitaAlSaldoDelTopeDespuesDeRB0005() {
        // Tras RB-0005: deducible 600.000 agotado y reembolsado 11.900.000 de un tope de 12.000.000
        asegurado("ASE-04", EstadoAsegurado.ACTIVO, POL_102);
        acumulados(dePoliza("POL-102"), "2026-02-15", 600_000, "ASE-04", 11_900_000);

        StepVerifier.create(useCase("2026-04-10").crearReembolso(solicitud("ASE-04", "2026-04-01", 1_000_000), CLAVE))
                .assertNext(r -> {
                    assertThat(r.getValorDeducible()).isZero();
                    assertThat(r.getValorReembolsado()).isEqualTo(100_000);
                    assertThat(r.getEstadoPago()).isEqualTo(EstadoPago.PENDIENTE);
                })
                .verifyComplete();
        verify(acumuladoGateway).sumarReembolsado(any(), eq(100_000L), eq(12_000_000L));
    }

    @Test
    void elValorReembolsadoSeTrunca() {
        asegurado("ASE-04", EstadoAsegurado.ACTIVO, POL_102);
        acumulados(dePoliza("POL-102"), "2026-02-15", 600_000, "ASE-04", 0);

        // 100.001 x 70 % = 70.000,7 -> 70.000
        StepVerifier.create(useCase("2026-04-10").crearReembolso(solicitud("ASE-04", "2026-04-01", 100_001), CLAVE))
                .assertNext(r -> assertThat(r.getValorReembolsado()).isEqualTo(70_000))
                .verifyComplete();
    }

    // ---------- Validaciones ----------

    @Test
    void reportaTodosLosObligatoriosSinLlamarGateways() {
        StepVerifier.create(useCase("2026-11-20").crearReembolso(Reembolso.builder().numeroFactura("  ").build(), null))
                .expectErrorSatisfies(e -> assertThat(((CampoObligatorioException) e).getCampos())
                        .containsExactly("aseguradoId", "fechaAtencion", "tipoGasto", "numeroFactura", "nitEmisor",
                                "valorFactura", "diagnosticoCie10", "Idempotency-Key"))
                .verify();
        verifyNoInteractions(aseguradoGateway, reembolsoGateway, acumuladoGateway, pagoPendienteGateway, transaccionGateway);
    }

    @Test
    void reportaTodosLosInvalidosSinLlamarGatewaysNiExponerValores() {
        Reembolso invalida = solicitud("ASE-01", "2026-11-21", 0).toBuilder()
                .diagnosticoCie10("gripa")
                .numeroFactura("F".repeat(31))
                .build();

        StepVerifier.create(useCase("2026-11-20").crearReembolso(invalida, "no-es-uuid"))
                .expectErrorSatisfies(e -> {
                    assertThat(e).isInstanceOf(CampoInvalidoException.class);
                    assertThat(((CampoInvalidoException) e).getMotivos()).containsOnlyKeys(
                            "fechaAtencion", "numeroFactura", "valorFactura", "diagnosticoCie10", "Idempotency-Key");
                    assertThat(e.getMessage()).doesNotContain("gripa");
                })
                .verify();
        verifyNoInteractions(aseguradoGateway, reembolsoGateway, acumuladoGateway, pagoPendienteGateway, transaccionGateway);
    }

    @Test
    void aseguradoInexistenteResponde404() {
        when(aseguradoGateway.consultarAsegurado("ASE-99")).thenReturn(Mono.empty());

        StepVerifier.create(useCase("2026-11-20").crearReembolso(solicitud("ASE-99", "2026-11-10", 100_000), CLAVE))
                .expectError(RecursoNoEncontradoException.class)
                .verify();
        verifyNoInteractions(reembolsoGateway, acumuladoGateway, pagoPendienteGateway, transaccionGateway);
    }

    // ---------- Idempotencia y factura duplicada ----------

    private void aseguradoActivoConClaveExistente(Reembolso existente) {
        when(aseguradoGateway.consultarAsegurado("ASE-01"))
                .thenReturn(Mono.just(new Asegurado("ASE-01", EstadoAsegurado.ACTIVO, POL_101)));
        when(reembolsoGateway.consultarPorClaveIdempotencia(CLAVE_UUID)).thenReturn(Mono.just(existente));
    }

    @Test
    void mismaClaveYMismaSolicitudDevuelveElExistenteSinRecalcular() {
        Reembolso nueva = solicitud("ASE-01", "2026-11-10", 100_000);
        Reembolso existente = nueva.toBuilder().id("RB-0010").hashSolicitud(ReembolsoUseCase.huella(nueva))
                .estado(EstadoReembolso.APROBADO).estadoPago(EstadoPago.ENVIADA).build();
        aseguradoActivoConClaveExistente(existente);

        StepVerifier.create(useCase("2026-11-20").crearReembolso(nueva, CLAVE))
                .expectNext(existente)
                .verifyComplete();
        verify(reembolsoGateway, never()).registrarReembolso(any());
        verifyNoInteractions(acumuladoGateway, pagoPendienteGateway, transaccionGateway);
    }

    @Test
    void laHuellaIgnoraEspaciosAlrededor() {
        Reembolso limpia = solicitud("ASE-01", "2026-11-10", 100_000);
        Reembolso conEspacios = limpia.toBuilder().numeroFactura(" FE-1 ").aseguradoId(" ASE-01 ").build();
        Reembolso existente = limpia.toBuilder().id("RB-0010").hashSolicitud(ReembolsoUseCase.huella(limpia)).build();
        aseguradoActivoConClaveExistente(existente);

        StepVerifier.create(useCase("2026-11-20").crearReembolso(conEspacios, CLAVE))
                .expectNext(existente)
                .verifyComplete();
    }

    @Test
    void mismaClaveConOtraSolicitudResponde422() {
        Reembolso original = solicitud("ASE-01", "2026-11-10", 100_000);
        Reembolso existente = original.toBuilder().id("RB-0010").hashSolicitud(ReembolsoUseCase.huella(original)).build();
        aseguradoActivoConClaveExistente(existente);

        StepVerifier.create(useCase("2026-11-20").crearReembolso(solicitud("ASE-01", "2026-11-10", 999_000), CLAVE))
                .expectError(ClaveIdempotenciaReutilizadaException.class)
                .verify();
        verifyNoInteractions(acumuladoGateway, transaccionGateway);
    }

    @Test
    void carreraDeIdempotenciaDevuelveElReembolsoDeLaOtraInstancia() {
        Reembolso nueva = solicitud("ASE-01", "2026-11-10", 100_000);
        Reembolso ganador = nueva.toBuilder().id("RB-0011").hashSolicitud(ReembolsoUseCase.huella(nueva)).build();
        when(aseguradoGateway.consultarAsegurado("ASE-01"))
                .thenReturn(Mono.just(new Asegurado("ASE-01", EstadoAsegurado.ACTIVO, POL_101)));
        when(reembolsoGateway.consultarPorClaveIdempotencia(CLAVE_UUID))
                .thenReturn(Mono.empty(), Mono.just(ganador));
        acumulados(dePoliza("POL-101"), "2026-08-01", 0, "ASE-01", 0);
        doReturn(Mono.error(new RestriccionUnicaException("ux_reembolso_clave_idempotencia", null)))
                .when(reembolsoGateway).registrarReembolso(any());

        StepVerifier.create(useCase("2026-11-20").crearReembolso(nueva, CLAVE))
                .expectNext(ganador)
                .verifyComplete();
        verifyNoInteractions(pagoPendienteGateway);
    }

    @Test
    void facturaYaAprobadaConOtraClaveResponde409() {
        when(aseguradoGateway.consultarAsegurado("ASE-01"))
                .thenReturn(Mono.just(new Asegurado("ASE-01", EstadoAsegurado.ACTIVO, POL_101)));
        when(reembolsoGateway.consultarPorClaveIdempotencia(CLAVE_UUID)).thenReturn(Mono.empty());
        acumulados(dePoliza("POL-101"), "2026-08-01", 0, "ASE-01", 0);
        doReturn(Mono.error(new RestriccionUnicaException("ux_reembolso_factura_aprobada", null)))
                .when(reembolsoGateway).registrarReembolso(any());

        StepVerifier.create(useCase("2026-11-20").crearReembolso(solicitud("ASE-01", "2026-11-10", 500_000), CLAVE))
                .expectErrorSatisfies(e -> {
                    assertThat(e).isInstanceOf(RecursoDuplicadoException.class);
                    assertThat(e.getMessage()).contains("900123456/FE-1");
                })
                .verify();
        verifyNoInteractions(pagoPendienteGateway);
    }

    // ---------- Orden de bloqueo y contenido persistido ----------

    @Test
    void bloqueaDeducibleAntesQueTopeYTodoDentroDeLaTransaccion() {
        asegurado("ASE-03", EstadoAsegurado.ACTIVO, POL_101);
        acumulados(dePoliza("POL-101"), "2026-08-01", 350_000, "ASE-03", 0);

        StepVerifier.create(useCase("2026-11-20").crearReembolso(solicitud("ASE-03", "2026-11-10", 200_000), CLAVE))
                .expectNextCount(1)
                .verifyComplete();

        InOrder orden = inOrder(transaccionGateway, acumuladoGateway, reembolsoGateway, pagoPendienteGateway);
        orden.verify(transaccionGateway).enTransaccion(any());
        orden.verify(acumuladoGateway).bloquearDeducible(dePoliza("POL-101"), LocalDate.parse("2026-08-01"));
        orden.verify(acumuladoGateway).bloquearAcumuladoAsegurado("ASE-03", LocalDate.parse("2026-08-01"));
        orden.verify(reembolsoGateway).registrarReembolso(any());
        orden.verify(acumuladoGateway).sumarDeducible(any(), eq(50_000L), eq(400_000L));
        orden.verify(acumuladoGateway).sumarReembolsado(any(), eq(120_000L), eq(20_000_000L));
        orden.verify(pagoPendienteGateway).registrarPagoPendiente(any());
    }

    @Test
    void persisteFechaDeSolicitudClaveYHuella() {
        asegurado("ASE-07", EstadoAsegurado.ACTIVO, POL_900);
        acumulados(deAsegurado("ASE-07"), "2026-01-01", 0, "ASE-07", 0);
        Reembolso nueva = solicitud("ASE-07", "2026-05-11", 400_000);

        StepVerifier.create(useCase("2026-05-19").crearReembolso(nueva, CLAVE)).expectNextCount(1).verifyComplete();

        ArgumentCaptor<Reembolso> captor = ArgumentCaptor.forClass(Reembolso.class);
        verify(reembolsoGateway).registrarReembolso(captor.capture());
        Reembolso guardado = captor.getValue();
        assertThat(guardado.getFechaSolicitud()).isEqualTo(LocalDate.parse("2026-05-19"));
        assertThat(guardado.getClaveIdempotencia()).isEqualTo(CLAVE_UUID);
        assertThat(guardado.getHashSolicitud()).hasSize(64).isEqualTo(ReembolsoUseCase.huella(nueva));
        assertThat(guardado.getAnioPolizaDesde()).isEqualTo(LocalDate.parse("2026-01-01"));
    }

    @Test
    void elToStringNoExponeElDiagnostico() {
        assertThat(solicitud("ASE-01", "2026-11-10", 1).toString()).doesNotContain("F321");
    }

    // ---------- Consulta ----------

    @Test
    void consultarReembolsoInexistenteResponde404() {
        when(reembolsoGateway.consultarReembolso("RB-9999")).thenReturn(Mono.empty());

        StepVerifier.create(useCase("2026-11-20").consultarReembolso("RB-9999"))
                .expectError(RecursoNoEncontradoException.class)
                .verify();
    }

    @Test
    void consultarReembolsoExistente() {
        Reembolso rb = Reembolso.builder().id("RB-0001").build();
        when(reembolsoGateway.consultarReembolso("RB-0001")).thenReturn(Mono.just(rb));

        StepVerifier.create(useCase("2026-11-20").consultarReembolso("RB-0001")).expectNext(rb).verifyComplete();
    }
}
