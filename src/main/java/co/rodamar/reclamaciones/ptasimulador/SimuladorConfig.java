package co.rodamar.reclamaciones.ptasimulador;

import java.time.Clock;
import java.util.Random;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Activa el simulador de la PTA dentro del mismo proceso (perfil local y pruebas) cuando
 * pta-simulador.habilitado=true. En producción no existe: la propiedad es falsa por defecto.
 */
@Configuration
@ConditionalOnBooleanProperty("pta-simulador.habilitado")
public class SimuladorConfig {

	@Bean
	SimuladorPta simuladorPta(SimuladorProperties props, Clock reloj) {
		return new SimuladorPta(props, reloj, new Random());
	}
}
