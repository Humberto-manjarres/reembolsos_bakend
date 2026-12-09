package co.condorsal.reembolsos.infraestructure.driven_adapters.reactive_repository.reembolso_r2dbc;

import co.condorsal.reembolsos.domain.model.reembolso.Reembolso;
import org.mapstruct.Mapper;

@Mapper
public interface ReembolsoTransformerRepository {
    ReembolsoEntity toEntity(Reembolso reembolso);

    Reembolso toDomain(ReembolsoEntity entity);
}
