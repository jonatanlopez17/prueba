package co.rodamar.reclamaciones.dominio;

/**
 * Resultado de liquidar un aviso.
 *
 * @param tipoPerdida       nulo si se rechazó antes de clasificar la pérdida
 * @param deducibleAplicado nulo si se rechazó
 */
public record Liquidacion(
		EstadoReclamacion estado,
		MotivoRechazo motivoRechazo,
		TipoPerdida tipoPerdida,
		Long deducibleAplicado,
		long indemnizacion,
		boolean avisoExtemporaneo,
		EstadoOrden estadoOrden) {

	static Liquidacion rechazo(MotivoRechazo motivo, TipoPerdida tipoPerdida, boolean extemporaneo) {
		return new Liquidacion(EstadoReclamacion.RECHAZADO, motivo, tipoPerdida, null, 0L, extemporaneo,
				EstadoOrden.NO_APLICA);
	}
}
