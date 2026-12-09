package co.condorsal.reembolsos.application;

import co.condorsal.reembolsos.domain.model.acumulado.gateway.AcumuladoGateway;
import co.condorsal.reembolsos.domain.model.asegurado.gateway.AseguradoGateway;
import co.condorsal.reembolsos.domain.model.pago.gateway.PagoPendienteGateway;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.ReembolsoGateway;
import co.condorsal.reembolsos.domain.model.reembolso.gateway.TransaccionGateway;
import co.condorsal.reembolsos.domain.usecase.acumulado.AcumuladoUseCase;
import co.condorsal.reembolsos.domain.usecase.reembolso.ReembolsoUseCase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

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
}
