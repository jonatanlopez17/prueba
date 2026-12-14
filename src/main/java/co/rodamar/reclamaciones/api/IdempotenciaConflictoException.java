package co.rodamar.reclamaciones.api;

/** El Idempotency-Key ya se usó con un cuerpo distinto. */
public class IdempotenciaConflictoException extends RuntimeException {

	public IdempotenciaConflictoException() {
		super("El Idempotency-Key ya se usó con un cuerpo de solicitud distinto");
	}
}
