package co.condorsal.reembolsos.domain.model.pago;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HorarioSptTest {

    private static final HorarioSpt HORARIO = new HorarioSpt(
            EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY), LocalTime.of(6, 0), LocalTime.of(20, 0));

    @Test
    void aperturaIncluidaYCierreExcluido() {
        assertThat(HORARIO.permiteEnvio(LocalDateTime.parse("2026-03-10T06:00:00"))).isTrue();
        assertThat(HORARIO.permiteEnvio(LocalDateTime.parse("2026-03-10T19:59:59"))).isTrue();
        assertThat(HORARIO.permiteEnvio(LocalDateTime.parse("2026-03-10T05:59:59"))).isFalse();
        assertThat(HORARIO.permiteEnvio(LocalDateTime.parse("2026-03-10T20:00:00"))).isFalse();
    }

    @Test
    void elDomingoNoSeEnvia() {
        assertThat(HORARIO.permiteEnvio(LocalDateTime.parse("2026-03-08T10:00:00"))).isFalse();
    }

    @Test
    void proximaAperturaAntesDeAbrirEsElMismoDia() {
        assertThat(HORARIO.proximaApertura(LocalDateTime.parse("2026-03-10T05:00:00")))
                .isEqualTo(LocalDateTime.parse("2026-03-10T06:00:00"));
    }

    @Test
    void proximaAperturaDelSabadoEnLaNocheEsElLunes() {
        assertThat(HORARIO.proximaApertura(LocalDateTime.parse("2026-03-07T20:00:00")))
                .isEqualTo(LocalDateTime.parse("2026-03-09T06:00:00"));
    }

    @Test
    void horarioSinDiasOConCierreAntesDeLaAperturaEsInvalido() {
        assertThatThrownBy(() -> new HorarioSpt(Set.of(), LocalTime.of(6, 0), LocalTime.of(20, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HorarioSpt(Set.of(DayOfWeek.MONDAY), LocalTime.of(20, 0), LocalTime.of(6, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
