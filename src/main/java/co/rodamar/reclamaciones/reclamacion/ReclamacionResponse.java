package co.rodamar.reclamaciones.reclamacion;

import java.time.LocalDate;
import java.time.LocalDateTime;

import co.rodamar.reclamaciones.dominio.Amparo;
import co.rodamar.reclamaciones.dominio.EstadoOrden;
import co.rodamar.reclamaciones.dominio.EstadoReclamacion;
import co.rodamar.reclamaciones.dominio.MotivoRechazo;
import co.rodamar.reclamaciones.dominio.TipoPerdida;

/** Representación pública de una reclamación. No incluye datos personales del conductor ni el celular. */
public record ReclamacionResponse(
		String id,
		String numeroReclamacion,
		String placa,
		String poliza,
		Amparo amparo,
		LocalDateTime ocurrencia,
		LocalDate fechaAviso,
		String ciudad,
		Long valorReparacion,
		EstadoReclamacion estado,
		MotivoRechazo motivoRechazo,
		TipoPerdida tipoPerdida,
		Long deducibleAplicado,
		long indemnizacion,
		boolean avisoExtemporaneo,
		EstadoOrden estadoOrden,
		String ordenId,
		String codigoTaller) {

	static ReclamacionResponse de(Reclamacion r) {
		return new ReclamacionResponse(r.getId(), r.getNumeroReclamacion(), r.getPlaca(), r.getPolizaId(),
				r.getAmparo(), r.getOcurrencia(), r.getFechaAviso(), r.getCiudad(), r.getValorReparacion(),
				r.getEstado(), r.getMotivoRechazo(), r.getTipoPerdida(), r.getDeducibleAplicado(),
				r.getIndemnizacion(), r.isAvisoExtemporaneo(), r.getEstadoOrden(), r.getOrdenId(),
				r.getCodigoTaller());
	}
}
