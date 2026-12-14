package co.rodamar.reclamaciones;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ReclamacionesApplication {

	public static void main(String[] args) {
		SpringApplication.run(ReclamacionesApplication.class, args);
	}
}
