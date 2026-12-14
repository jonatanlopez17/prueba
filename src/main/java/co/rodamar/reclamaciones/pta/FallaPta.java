package co.rodamar.reclamaciones.pta;

public enum FallaPta {
	/** 503 MANTENIMIENTO: ventana semanal, domingos 00:00-04:00. */
	MANTENIMIENTO,
	/** 429 LIMITE_EXCEDIDO. */
	LIMITE_EXCEDIDO,
	/** 503 u otra falla del servidor o de red. */
	NO_DISPONIBLE
}
