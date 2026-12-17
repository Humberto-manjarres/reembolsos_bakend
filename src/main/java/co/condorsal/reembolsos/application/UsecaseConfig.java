package co.condorsal.reembolsos.application;

import co.condorsal.reembolsos.domain.model.acumulado.gateway.AcumuladoGateway;
import co.condorsal.reembolsos.domain.model.asegurado.gateway.AseguradoGateway;
import co.condorsal.reembolsos.domain.model.pago.HorarioSpt;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoConsumerGateway;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoPendienteGateway;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.ReembolsoGateway;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.TransaccionGateway;
import co.condorsal.reembolsos.domain.usecase.acumulado.AcumuladoUseCase;
import co.condorsal.reembolsos.domain.usecase.pago.PagoUseCase;
import co.condorsal.reembolsos.domain.usecase.reembolso.ReembolsoUseCase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.stream.Collectors;

@Configuration
public class UsecaseConfig {

    /** Fechas de negocio en hora de Colombia, sin importar la zona del servidor (D-30). */
    @Bean
    public Clock clock(@Value("${app.zona-horaria:America/Bogota}") String zonaHoraria) {
        return Clock.system(ZoneId.of(zonaHoraria));
    }

    @Bean
    public ReembolsoUseCase reembolsoUseCase(ReembolsoGateway reembolsoGateway, AseguradoGateway aseguradoGateway,
                                             AcumuladoGateway acumuladoGateway, PagoPendienteGateway pagoPendienteGateway,
                                             TransaccionGateway transaccionGateway, Clock clock) {
        return new ReembolsoUseCase(reembolsoGateway, aseguradoGateway, acumuladoGateway, pagoPendienteGateway,
                transaccionGateway, clock);
    }

    @Bean
    public AcumuladoUseCase acumuladoUseCase(AseguradoGateway aseguradoGateway, AcumuladoGateway acumuladoGateway,
                                             Clock clock) {
        return new AcumuladoUseCase(aseguradoGateway, acumuladoGateway, clock);
    }

    /** Horario del SPT en hora local; configurable por entorno (p. ej. ampliarlo para una demo con el simulador). */
    @Bean
    public HorarioSpt horarioSpt(@Value("${spt.horario.dias}") String dias,
                                 @Value("${spt.horario.apertura}") String apertura,
                                 @Value("${spt.horario.cierre}") String cierre) {
        return new HorarioSpt(
                Arrays.stream(dias.split(",")).map(String::trim).map(DayOfWeek::valueOf).collect(Collectors.toSet()),
                LocalTime.parse(apertura.trim()),
                LocalTime.parse(cierre.trim()));
    }

    @Bean
    public PagoUseCase pagoUseCase(PagoPendienteGateway pagoPendienteGateway, PagoConsumerGateway pagoConsumerGateway,
                                   AseguradoGateway aseguradoGateway, ReembolsoGateway reembolsoGateway,
                                   TransaccionGateway transaccionGateway, HorarioSpt horarioSpt, Clock clock) {
        return new PagoUseCase(pagoPendienteGateway, pagoConsumerGateway, aseguradoGateway, reembolsoGateway,
                transaccionGateway, horarioSpt, clock);
    }
}
