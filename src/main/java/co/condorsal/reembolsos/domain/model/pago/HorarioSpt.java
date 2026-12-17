package co.condorsal.reembolsos.domain.model.pago;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Set;

/** Ventana en la que el SPT recibe órdenes, en hora local (Bogotá): [apertura, cierre) los días indicados. */
public record HorarioSpt(Set<DayOfWeek> dias, LocalTime apertura, LocalTime cierre) {

    public HorarioSpt {
        if (dias == null || dias.isEmpty() || apertura == null || cierre == null || !cierre.isAfter(apertura)) {
            throw new IllegalArgumentException("Horario del SPT inválido");
        }
        dias = Set.copyOf(dias);
    }

    public boolean permiteEnvio(LocalDateTime momento) {
        LocalTime hora = momento.toLocalTime();
        return dias.contains(momento.getDayOfWeek()) && !hora.isBefore(apertura) && hora.isBefore(cierre);
    }

    /** Primera apertura estrictamente posterior al momento dado. */
    public LocalDateTime proximaApertura(LocalDateTime momento) {
        for (int dia = 0; dia <= 7; dia++) {
            LocalDateTime candidata = momento.toLocalDate().plusDays(dia).atTime(apertura);
            if (dias.contains(candidata.getDayOfWeek()) && candidata.isAfter(momento)) {
                return candidata;
            }
        }
        throw new IllegalStateException("Sin apertura en la próxima semana");
    }
}
