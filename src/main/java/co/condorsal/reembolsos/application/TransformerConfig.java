package co.condorsal.reembolsos.application;

import co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.reembolso_r2dbc.ReembolsoTransformerRepository;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.acumulado.AcumuladoTransformer;
import co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.reembolso.ReembolsoTransformer;
import org.mapstruct.factory.Mappers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TransformerConfig {

    @Bean
    public ReembolsoTransformer reembolsoTransformer() {
        return Mappers.getMapper(ReembolsoTransformer.class);
    }

    @Bean
    public AcumuladoTransformer acumuladoTransformer() {
        return Mappers.getMapper(AcumuladoTransformer.class);
    }

    @Bean
    public ReembolsoTransformerRepository reembolsoTransformerRepository() {
        return Mappers.getMapper(ReembolsoTransformerRepository.class);
    }
}
