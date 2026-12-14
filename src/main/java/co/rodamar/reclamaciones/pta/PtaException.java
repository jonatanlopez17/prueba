package co.rodamar.reclamaciones.pta;

/** Falla de una consulta a la PTA (token, talleres u órdenes por número). */
public class PtaException extends RuntimeException {

	private final FallaPta falla;

	public PtaException(FallaPta falla, String mensaje) {
		super(mensaje);
		this.falla = falla;
	}

	public PtaException(FallaPta falla, String mensaje, Throwable causa) {
		super(mensaje, causa);
		this.falla = falla;
	}

	public FallaPta getFalla() {
		return falla;
	}
}
