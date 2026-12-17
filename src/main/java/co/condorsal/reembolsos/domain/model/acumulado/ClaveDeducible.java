package co.condorsal.reembolsos.domain.model.acumulado;

import co.condorsal.reembolsos.domain.model.poliza.Poliza;
import co.condorsal.reembolsos.domain.model.poliza.TipoPoliza;

/** Ámbito al que se carga el deducible. Único lugar donde se decide (prevención de INC-8830). */
public record ClaveDeducible(AmbitoDeducible ambito, String ambitoId) {

    /**
     * TODO: Patrón de diseño factory method
     * Familiar: el deducible es de la póliza. Colectiva: es de cada asegurado.
     *   Resultado:
     *   FAMILIAR  → new ClaveDeducible(POLIZA, poliza.getId())
     *   COLECTIVA → new ClaveDeducible(ASEGURADO, aseguradoId)
     * */
    public static ClaveDeducible de(Poliza poliza, String aseguradoId) {
        return poliza.getTipo() == TipoPoliza.FAMILIAR
                ? new ClaveDeducible(AmbitoDeducible.POLIZA, poliza.getId())
                : new ClaveDeducible(AmbitoDeducible.ASEGURADO, aseguradoId);
    }
}
