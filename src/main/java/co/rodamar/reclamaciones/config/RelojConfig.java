package co.rodamar.reclamaciones.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Reloj único del servicio en hora de Colombia. La fecha de aviso y el plazo de aviso
 * se calculan con este reloj; las pruebas lo reemplazan por uno fijo.
 */
@Configuration
public class RelojConfig {

	public static final ZoneId ZONA_COLOMBIA = ZoneId.of("America/Bogota");

	@Bean
	Clock reloj() {
		return Clock.system(ZONA_COLOMBIA);
	}
}
