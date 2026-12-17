package co.condorsal.reembolsos.domain.model.asegurado;

import lombok.Builder;
import lombok.ToString;
import lombok.Value;

/** Datos que necesita el SPT para pagar. Documento y cuenta son sensibles (Ley 1581): fuera de toString. */
@Value
@Builder
public class DatosPago {
    String tipoDocumento;
    @ToString.Exclude
    String numeroDocumento;
    String banco;
    String tipoCuenta;
    @ToString.Exclude
    String numeroCuenta;
}
