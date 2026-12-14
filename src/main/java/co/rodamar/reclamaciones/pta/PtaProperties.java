package co.rodamar.reclamaciones.pta;

import java.time.Duration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Configuración de la integración con la PTA. Las credenciales se leen de variables de entorno. */
@Validated
@ConfigurationProperties("pta")
public record PtaProperties(
		@NotBlank String url,
		@NotBlank String clientId,
		@NotBlank String clientSecret,
		@NotBlank String codigoAseguradora,
		@NotNull Duration timeoutConexion,
		@NotNull Duration timeoutLectura,
		/** Solicitudes por segundo hacia la PTA, sumando token, consultas y órdenes. Contrato: máximo 2. */
		@Positive double limitePorSegundo,
		@NotNull Duration cacheTalleres,
		@Valid @NotNull Procesador procesador) {

	public record Procesador(
			boolean habilitado,
			@NotNull Duration intervalo,
			@Positive int lote,
			@Positive int maxIntentos,
			@NotNull Duration esperaBase,
			@NotNull Duration esperaMaxima,
			/** Vigencia del bloqueo de líder; se renueva antes de cada orden. */
			@NotNull Duration bloqueo) {
	}

	@Override
	public String toString() {
		return "PtaProperties[url=" + url + ", clientId=" + clientId + "]";
	}
}
