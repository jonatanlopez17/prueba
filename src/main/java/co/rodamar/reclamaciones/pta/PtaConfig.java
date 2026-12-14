package co.rodamar.reclamaciones.pta;

import java.net.http.HttpClient;
import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

@Configuration
@EnableScheduling
public class PtaConfig {

	@Bean
	LimitadorTasa limitadorTasaPta(PtaProperties props) {
		return new LimitadorTasa(props.limitePorSegundo());
	}

	@Bean
	PtaPuerto ptaPuerto(PtaProperties props, LimitadorTasa limitadorTasaPta, Clock reloj) {
		HttpClient http = HttpClient.newBuilder().connectTimeout(props.timeoutConexion()).build();
		JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(http);
		// La PTA tiene p99 de 11 s. El cliente espera un poco más porque el envío es asíncrono:
		// cortar antes solo produciría más resultados inciertos.
		fabrica.setReadTimeout(props.timeoutLectura());
		return new PtaClienteHttp(RestClient.builder().requestFactory(fabrica), props, limitadorTasaPta, reloj);
	}
}
