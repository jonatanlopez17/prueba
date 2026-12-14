package co.rodamar.reclamaciones.config;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Tokens de servicio de los canales (app de Rodamar y línea de asistencia).
 * Se leen de la variable de entorno CANAL_TOKENS (separados por coma); el servicio
 * no arranca si no hay ninguno.
 */
@Validated
@ConfigurationProperties("seguridad.canal")
public record CanalProperties(@NotEmpty List<String> tokens) {
}
