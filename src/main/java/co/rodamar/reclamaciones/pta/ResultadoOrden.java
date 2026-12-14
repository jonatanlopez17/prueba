package co.rodamar.reclamaciones.pta;

/** Resultado de POST /pta/v1/ordenes, ya clasificado para decidir qué hacer. */
public sealed interface ResultadoOrden {

	/** 201: la orden quedó creada. */
	record Creada(String ordenId) implements ResultadoOrden {
	}

	/** 409: la placa ya tiene una orden abierta en ese taller (puede ser de otra reclamación). */
	record PlacaConOrdenAbierta(String ordenId) implements ResultadoOrden {
	}

	/** 422: TALLER_SIN_CUPO, MARCA_NO_ATENDIDA o VALOR_INVALIDO. Es definitivo para ese taller. */
	record Rechazada(String codigo) implements ResultadoOrden {
	}

	/** 429 o 503: la PTA no procesó la solicitud. Se reintenta más tarde. */
	record NoProcesada(FallaPta falla) implements ResultadoOrden {
	}

	/**
	 * Corte por tiempo, error de red o 5xx: la orden pudo quedar creada. Antes de reintentar hay que
	 * consultar GET /pta/v1/ordenes?numeroReclamacion=...
	 */
	record Incierta(String motivo) implements ResultadoOrden {
	}
}
