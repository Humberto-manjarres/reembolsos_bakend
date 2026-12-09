package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.reembolso;

import co.condorsal.reembolsos.domain.model.reembolso.Reembolso;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface ReembolsoTransformer {

    /** El cliente no puede enviar datos que asigna el servidor. */
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "fechaSolicitud", ignore = true)
    @Mapping(target = "anioPolizaDesde", ignore = true)
    @Mapping(target = "valorDeducible", ignore = true)
    @Mapping(target = "valorReembolsado", ignore = true)
    @Mapping(target = "estado", ignore = true)
    @Mapping(target = "motivoRechazo", ignore = true)
    @Mapping(target = "estadoPago", ignore = true)
    @Mapping(target = "ordenPago", ignore = true)
    @Mapping(target = "claveIdempotencia", ignore = true)
    @Mapping(target = "hashSolicitud", ignore = true)
    Reembolso toDomain(SolicitudReembolsoDTO dto);

    ReembolsoCreadoDTO toCreadoDTO(Reembolso reembolso);

    ReembolsoDTO toDTO(Reembolso reembolso);
}
