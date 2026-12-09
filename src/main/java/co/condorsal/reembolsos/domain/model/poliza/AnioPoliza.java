package co.condorsal.reembolsos.domain.model.poliza;

import java.time.LocalDate;

/** Periodo de 12 meses desde inicio_vigencia o uno de sus aniversarios, recortado al fin de vigencia. */
public record AnioPoliza(LocalDate desde, LocalDate hasta) {
}
