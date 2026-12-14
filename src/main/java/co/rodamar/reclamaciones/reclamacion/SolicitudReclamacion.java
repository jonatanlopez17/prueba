package co.rodamar.reclamaciones.reclamacion;

import co.rodamar.reclamaciones.dominio.Amparo;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Cuerpo de POST /reclamaciones. */
public record SolicitudReclamacion(
		@NotBlank @Pattern(regexp = "^[A-Z]{3}[0-9]{2}[0-9A-Z]$", message = "debe ser una placa colombiana, p. ej. ABC123") String placa,
		@NotNull Amparo amparo,
		@NotBlank String ocurrencia,
		@NotBlank @Size(max = 80) String ciudad,
		@Positive Long valorReparacion,
		@Size(max = 500) String descripcion,
		@NotBlank @Pattern(regexp = "^[0-9]{10}$", message = "debe tener 10 dígitos") String celularContacto,
		@Valid Conductor conductor) {

	public record Conductor(
			@NotBlank @Pattern(regexp = "^(CC|CE|TI|PA|PPT)$", message = "debe ser CC, CE, TI, PA o PPT") String tipoDocumento,
			@NotBlank @Pattern(regexp = "^[0-9A-Za-z]{3,20}$", message = "formato de documento inválido") String documento,
			@NotBlank @Size(max = 120) String nombre) {

		@Override
		public String toString() {
			return "Conductor[***]";
		}
	}

	@AssertTrue(message = "valorReparacion es obligatorio en DANOS y debe estar ausente en HURTO")
	public boolean isValorReparacionCoherente() {
		if (amparo == null) {
			return true;
		}
		return amparo == Amparo.DANOS ? valorReparacion != null : valorReparacion == null;
	}

	@AssertTrue(message = "conductor es obligatorio en DANOS")
	public boolean isConductorPresenteEnDanos() {
		return amparo != Amparo.DANOS || conductor != null;
	}

	@Override
	public String toString() {
		return "SolicitudReclamacion[placa=" + placa + ", amparo=" + amparo + "]";
	}
}
