package co.condorsal.reembolsos.domain.model.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/** Formato o rango inválido. El motivo nunca incluye el valor recibido (puede ser sensible). */
public class CampoInvalidoException extends RuntimeException {
    private final String recurso;
    private final Map<String, String> motivos;

    public CampoInvalidoException(String recurso, Map<String, String> motivos) {
        super(recurso + ": campos inválidos: " + motivos.entrySet().stream()
                .map(e -> e.getKey() + " (" + e.getValue() + ")")
                .collect(Collectors.joining(", ")));
        this.recurso = recurso;
        this.motivos = Collections.unmodifiableMap(new LinkedHashMap<>(motivos));
    }

    public String getRecurso() { return recurso; }

    public Map<String, String> getMotivos() { return motivos; }
}
