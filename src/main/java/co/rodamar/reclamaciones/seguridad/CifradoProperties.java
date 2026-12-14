package co.rodamar.reclamaciones.seguridad;

import jakarta.validation.constraints.NotBlank;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Clave AES-256 en Base64 (32 bytes), leída de la variable de entorno CIFRADO_CLAVE.
 * En producción vendría de un gestor de secretos (KMS / Vault).
 */
@Validated
@ConfigurationProperties("seguridad.cifrado")
public record CifradoProperties(@NotBlank String clave) {
}
