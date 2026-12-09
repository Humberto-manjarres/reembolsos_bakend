package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.acumulado;

import co.condorsal.reembolsos.domain.model.acumulado.ResumenAcumulado;
import org.mapstruct.Mapper;

@Mapper
public interface AcumuladoTransformer {
    AcumuladoDTO toDTO(ResumenAcumulado resumen);
}
