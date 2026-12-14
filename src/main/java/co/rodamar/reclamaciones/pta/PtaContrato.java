package co.rodamar.reclamaciones.pta;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Mensajes del contrato de la Plataforma de Talleres Aliados (sección 4.2). Los comparten el
 * cliente, el simulador y la prueba de contrato.
 */
public final class PtaContrato {

	private PtaContrato() {
	}

	public static final String RUTA_TOKEN = "/pta/v1/token";
	public static final String RUTA_TALLERES = "/pta/v1/talleres";
	public static final String RUTA_ORDENES = "/pta/v1/ordenes";

	public static final String TALLER_SIN_CUPO = "TALLER_SIN_CUPO";
	public static final String MARCA_NO_ATENDIDA = "MARCA_NO_ATENDIDA";
	public static final String VALOR_INVALIDO = "VALOR_INVALIDO";
	public static final String PLACA_CON_ORDEN_ABIERTA = "PLACA_CON_ORDEN_ABIERTA";
	public static final String LIMITE_EXCEDIDO = "LIMITE_EXCEDIDO";
	public static final String MANTENIMIENTO = "MANTENIMIENTO";

	public record TokenSolicitud(String clientId, String clientSecret) {
		@Override
		public String toString() {
			return "TokenSolicitud[clientId=" + clientId + "]";
		}
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record TokenRespuesta(String accessToken, long expiraEn) {
		@Override
		public String toString() {
			return "TokenRespuesta[expiraEn=" + expiraEn + "]";
		}
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Taller(String codigoTaller, String nombre, int cupoDisponible) {
	}

	/**
	 * Cuerpo de POST /pta/v1/ordenes. Solo lleva el celular como dato personal porque el taller lo
	 * necesita para contactar al asegurado; los datos del conductor nunca se envían.
	 */
	public record OrdenSolicitud(String codigoAseguradora, String numeroReclamacion, String placa, String marca,
			String codigoTaller, long valorAutorizado, long deducibleCliente, String celularContacto) {
		@Override
		public String toString() {
			return "OrdenSolicitud[numero=" + numeroReclamacion + ", placa=" + placa + ", taller=" + codigoTaller + "]";
		}
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record OrdenCreada(String ordenId, LocalDate fechaIngresoSugerida) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record ErrorPta(String codigo, String ordenId) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record OrdenPta(String ordenId, String numeroReclamacion, String placa, String codigoTaller,
			String estado) {
	}
}
