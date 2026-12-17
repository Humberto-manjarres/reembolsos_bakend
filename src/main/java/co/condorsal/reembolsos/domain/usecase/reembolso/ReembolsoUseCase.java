package co.condorsal.reembolsos.domain.usecase.reembolso;

import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoAsegurado;
import co.condorsal.reembolsos.domain.model.acumulado.AcumuladoDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.ClaveDeducible;
import co.condorsal.reembolsos.domain.model.acumulado.gateway.AcumuladoGateway;
import co.condorsal.reembolsos.domain.model.asegurado.Asegurado;
import co.condorsal.reembolsos.domain.model.asegurado.gateway.AseguradoGateway;
import co.condorsal.reembolsos.domain.model.exception.CampoInvalidoException;
import co.condorsal.reembolsos.domain.model.exception.CampoObligatorioException;
import co.condorsal.reembolsos.domain.model.exception.ClaveIdempotenciaReutilizadaException;
import co.condorsal.reembolsos.domain.model.exception.RecursoDuplicadoException;
import co.condorsal.reembolsos.domain.model.exception.RecursoNoEncontradoException;
import co.condorsal.reembolsos.domain.model.exception.RestriccionUnicaException;
import co.condorsal.reembolsos.domain.model.pago.PagoPendiente;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoPendienteGateway;
import co.condorsal.reembolsos.domain.model.poliza.AnioPoliza;
import co.condorsal.reembolsos.domain.model.poliza.Poliza;
import co.condorsal.reembolsos.domain.model.reembolso.EstadoPago;
import co.condorsal.reembolsos.domain.model.reembolso.EstadoReembolso;
import co.condorsal.reembolsos.domain.model.reembolso.MotivoRechazo;
import co.condorsal.reembolsos.domain.model.reembolso.Reembolso;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.ReembolsoGateway;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.TransaccionGateway;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Decide solicitudes de reembolso. Orden: obligatorios → formato → asegurado (404) → idempotencia →
 * reglas de rechazo → transacción (bloqueo deducible → tope, cálculo, reembolso, acumulados, outbox).
 */
@RequiredArgsConstructor
public class ReembolsoUseCase {

    static final String RECURSO = "Reembolso";
    static final String RECURSO_ASEGURADO = "Asegurado";
    static final String RECURSO_FACTURA = "Factura";
    static final String CAMPO_CLAVE = "Idempotency-Key";
    static final long PLAZO_SOLICITUD_DIAS = 90;
    static final int MAX_NUMERO_FACTURA = 30;
    static final int MAX_NIT_EMISOR = 20;

    private static final Pattern PATRON_CIE10 = Pattern.compile("^[A-Z][0-9]{2}[0-9A-Z]{0,4}$");
    private static final Pattern PATRON_UUID =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private final ReembolsoGateway reembolsoGateway;
    private final AseguradoGateway aseguradoGateway;
    private final AcumuladoGateway acumuladoGateway;
    private final PagoPendienteGateway pagoPendienteGateway;
    private final TransaccionGateway transaccionGateway;
    private final Clock clock;

    public Mono<Reembolso> crearReembolso(Reembolso solicitud, String claveIdempotencia) {
        List<String> faltantes = camposObligatoriosFaltantes(solicitud, claveIdempotencia);
        if (!faltantes.isEmpty()) {
            return Mono.error(new CampoObligatorioException(RECURSO, faltantes));
        }
        LocalDate hoy = LocalDate.now(clock);
        Map<String, String> invalidos = camposInvalidos(solicitud, claveIdempotencia, hoy);
        if (!invalidos.isEmpty()) {
            return Mono.error(new CampoInvalidoException(RECURSO, invalidos));
        }
        Reembolso normalizada = normalizar(solicitud);
        UUID clave = UUID.fromString(claveIdempotencia.trim());// se convierte en un objeto UUID.
        String huella = huella(normalizada);

        return aseguradoGateway.consultarAsegurado(normalizada.getAseguradoId())
                .switchIfEmpty(Mono.error(() ->
                        new RecursoNoEncontradoException(RECURSO_ASEGURADO, normalizada.getAseguradoId())))
                .flatMap(asegurado -> reembolsoGateway.consultarPorClaveIdempotencia(clave)//solo retorna un reembolso si existe
                        .flatMap(existente -> respuestaIdempotente(existente, huella))
                        .switchIfEmpty(Mono.defer(() -> decidir(normalizada, asegurado, clave, huella, hoy))))
                .onErrorResume(RestriccionUnicaException.class,
                        error -> resolverRestriccionUnica(normalizada, clave, huella));
    }

    public Mono<Reembolso> consultarReembolso(String id) {
        return reembolsoGateway.consultarReembolso(id)
                .switchIfEmpty(Mono.error(() -> new RecursoNoEncontradoException(RECURSO, id)));
    }

    private Mono<Reembolso> decidir(Reembolso solicitud, Asegurado asegurado, UUID clave, String huella, LocalDate hoy) {
        Reembolso base = solicitud.toBuilder()
                .id(null)
                .fechaSolicitud(hoy)
                .claveIdempotencia(clave)
                .hashSolicitud(huella)
                .ordenPago(null)
                .build();
        MotivoRechazo motivo = motivoRechazo(asegurado, solicitud.getFechaAtencion(), hoy);
        if (motivo != null) {
            return registrarRechazo(base, motivo);/** REGISTRAR REEMBOLSO RECHAZADO*/
        }
        return transaccionGateway.enTransaccion(() -> registrarAprobado(base, asegurado)); /** REGISTRAR REEMBOLSO APROBADO*/
    }

    /** Primer motivo que aplique, en orden: no activo → fuera de vigencia → fuera de plazo. */
    private static MotivoRechazo motivoRechazo(Asegurado asegurado, LocalDate fechaAtencion, LocalDate hoy) {
        if (!asegurado.estaActivo()) {
            return MotivoRechazo.ASEGURADO_NO_ACTIVO;
        }
        if (!asegurado.getPoliza().cubre(fechaAtencion)) {
            return MotivoRechazo.FUERA_DE_VIGENCIA;
        }
        if (ChronoUnit.DAYS.between(fechaAtencion, hoy) > PLAZO_SOLICITUD_DIAS) {
            return MotivoRechazo.FUERA_DE_PLAZO;
        }
        return null;
    }

    /** Los rechazos no consumen deducible ni tope: no se bloquean filas. */
    private Mono<Reembolso> registrarRechazo(Reembolso base, MotivoRechazo motivo) {
        return reembolsoGateway.siguienteId()
                .flatMap(id -> reembolsoGateway.registrarReembolso(base.toBuilder()
                        .id(id)
                        .anioPolizaDesde(null)
                        .valorDeducible(0L)
                        .valorReembolsado(0L)
                        .estado(EstadoReembolso.RECHAZADO)
                        .motivoRechazo(motivo)
                        .estadoPago(EstadoPago.NO_APLICA)
                        .build()));
    }

    private Mono<Reembolso> registrarAprobado(Reembolso base, Asegurado asegurado) {
        Poliza poliza = asegurado.getPoliza();
        AnioPoliza anio = poliza.anioPolizaDe(base.getFechaAtencion());
        ClaveDeducible claveDeducible = ClaveDeducible.de(poliza, asegurado.getId());

        return reembolsoGateway.siguienteId()
                .flatMap(id -> acumuladoGateway.bloquearDeducible(claveDeducible, anio.desde())
                        .flatMap(deducible -> acumuladoGateway.bloquearAcumuladoAsegurado(asegurado.getId(), anio.desde())
                                .flatMap(tope -> aplicar(base, id, poliza, anio, deducible, tope))));
    }

    private Mono<Reembolso> aplicar(Reembolso base, String id, Poliza poliza, AnioPoliza anio,
                                    AcumuladoDeducible deducible, AcumuladoAsegurado tope) {
        long valorFactura = base.getValorFactura();
        long saldoDeducible = Math.max(0, poliza.getDeducibleAnual() - deducible.deducibleConsumido());/**es lo que el asegurado todavía tiene que pagar de su bolsillo*/
        long deducibleAplicado = Math.min(valorFactura, saldoDeducible);/** se escoge el menor deducible_consumido*/
        long bruto = (valorFactura - deducibleAplicado) * poliza.getPorcentajeReembolso() / 100;
        long saldoTope = Math.max(0, poliza.getTopeAnualAsegurado() - tope.reembolsado());
        long valorReembolsado = Math.min(bruto, saldoTope);

        Reembolso aprobado = base.toBuilder()
                .id(id)
                .anioPolizaDesde(anio.desde())
                .valorDeducible(deducibleAplicado)
                .valorReembolsado(valorReembolsado)
                .estado(EstadoReembolso.APROBADO)
                .motivoRechazo(null)
                .estadoPago(valorReembolsado > 0 ? EstadoPago.PENDIENTE : EstadoPago.NO_APLICA)
                .build();

        return reembolsoGateway.registrarReembolso(aprobado)
                .flatMap(registrado -> acumuladoGateway.sumarDeducible(deducible, deducibleAplicado, poliza.getDeducibleAnual())
                        .then(Mono.defer(() -> acumuladoGateway.sumarReembolsado(tope, valorReembolsado, poliza.getTopeAnualAsegurado())))
                        .then(Mono.defer(() -> registrarPagoSiAplica(registrado)))
                        .thenReturn(registrado));
    }

    private Mono<Void> registrarPagoSiAplica(Reembolso reembolso) {
        if (reembolso.getValorReembolsado() <= 0) {
            return Mono.empty();
        }
        String referencia = reembolso.getId().replace("-", "");
        return pagoPendienteGateway.registrarPagoPendiente(new PagoPendiente(reembolso.getId(),
                reembolso.getAseguradoId(), referencia, reembolso.getValorReembolsado(), "Reembolso " + referencia));
    }

    /**
     * Otra solicitud ganó la carrera por la misma clave (respuesta idempotente o 422)
     * o la factura ya estaba aprobada con otra clave (409).
     */
    private Mono<Reembolso> resolverRestriccionUnica(Reembolso solicitud, UUID clave, String huella) {
        return reembolsoGateway.consultarPorClaveIdempotencia(clave)
                .flatMap(existente -> respuestaIdempotente(existente, huella))
                .switchIfEmpty(Mono.error(() -> new RecursoDuplicadoException(RECURSO_FACTURA,
                        solicitud.getNitEmisor() + "/" + solicitud.getNumeroFactura())));
    }

    private static Mono<Reembolso> respuestaIdempotente(Reembolso existente, String huella) {
        return huella.equals(existente.getHashSolicitud())//si son iguales, quiere decir que existe ese Hash en BD
                ? Mono.just(existente)// se retorna el mismo objeto reembolso
                : Mono.error(new ClaveIdempotenciaReutilizadaException());
    }

    private static List<String> camposObligatoriosFaltantes(Reembolso s, String claveIdempotencia) {
        List<String> faltantes = new ArrayList<>();
        if (estaVacio(s.getAseguradoId())) faltantes.add("aseguradoId");
        if (s.getFechaAtencion() == null) faltantes.add("fechaAtencion");
        if (s.getTipoGasto() == null) faltantes.add("tipoGasto");
        if (estaVacio(s.getNumeroFactura())) faltantes.add("numeroFactura");
        if (estaVacio(s.getNitEmisor())) faltantes.add("nitEmisor");
        if (s.getValorFactura() == null) faltantes.add("valorFactura");
        if (estaVacio(s.getDiagnosticoCie10())) faltantes.add("diagnosticoCie10");
        if (estaVacio(claveIdempotencia)) faltantes.add(CAMPO_CLAVE);
        return faltantes;
    }

    private static Map<String, String> camposInvalidos(Reembolso s, String claveIdempotencia, LocalDate hoy) {
        Map<String, String> invalidos = new LinkedHashMap<>();
        if (s.getFechaAtencion().isAfter(hoy)) invalidos.put("fechaAtencion", "no puede ser futura");
        if (s.getNumeroFactura().trim().length() > MAX_NUMERO_FACTURA)
            invalidos.put("numeroFactura", "máximo " + MAX_NUMERO_FACTURA + " caracteres");
        if (s.getNitEmisor().trim().length() > MAX_NIT_EMISOR)
            invalidos.put("nitEmisor", "máximo " + MAX_NIT_EMISOR + " caracteres");
        if (s.getValorFactura() <= 0) invalidos.put("valorFactura", "debe ser mayor que cero");
        if (!PATRON_CIE10.matcher(s.getDiagnosticoCie10().trim()).matches())
            invalidos.put("diagnosticoCie10", "no es un código CIE-10 válido");
        if (!PATRON_UUID.matcher(claveIdempotencia.trim()).matches()) invalidos.put(CAMPO_CLAVE, "debe ser un UUID");//valida si tiene formato UUID
        return invalidos;
    }

    private static Reembolso normalizar(Reembolso s) {
        return s.toBuilder()
                .aseguradoId(s.getAseguradoId().trim())
                .numeroFactura(s.getNumeroFactura().trim())
                .nitEmisor(s.getNitEmisor().trim())
                .diagnosticoCie10(s.getDiagnosticoCie10().trim())
                .build();
    }

    /** SHA-256 de los campos que deciden la solicitud. Excluye el diagnóstico (sensible, no cambia la decisión). */
    static String huella(Reembolso s) {
        String datos = String.join("|", s.getAseguradoId(), s.getFechaAtencion().toString(), s.getTipoGasto().name(),
                s.getNumeroFactura(), s.getNitEmisor(), String.valueOf(s.getValorFactura()));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(datos.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en la JVM", e);
        }
    }

    private static boolean estaVacio(String valor) {
        return valor == null || valor.isBlank();
    }
}
