package co.rodamar.reclamaciones.ptasimulador;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Comportamiento configurable del simulador de la PTA (solo para desarrollo y pruebas).
 *
 * @param latenciaMinima          latencia mínima de cada respuesta
 * @param latenciaMaxima          latencia máxima en el caso normal (uniforme entre mínima y máxima)
 * @param probabilidadLenta       probabilidad de una respuesta muy lenta (cola p99)
 * @param latenciaLenta           latencia de esas respuestas lentas
 * @param probabilidadError       probabilidad de responder 503 en POST /ordenes
 * @param probabilidadErrorTrasCrear fracción de esos 503 que ocurren después de crear la orden
 * @param limitePorSegundo        solicitudes por segundo antes de responder 429 (contrato: 2)
 * @param mantenimientoDominical  responde 503 MANTENIMIENTO los domingos de 00:00 a 04:00
 * @param talleres                talleres iniciales con su cupo
 */
@ConfigurationProperties("pta-simulador")
public record SimuladorProperties(
		boolean habilitado,
		String clientId,
		String clientSecret,
		Duration latenciaMinima,
		Duration latenciaMaxima,
		double probabilidadLenta,
		Duration latenciaLenta,
		double probabilidadError,
		double probabilidadErrorTrasCrear,
		int limitePorSegundo,
		boolean mantenimientoDominical,
		List<TallerSimulado> talleres) {

	public record TallerSimulado(String codigo, String nombre, String ciudad, List<String> marcas, int cupo) {
	}
}
