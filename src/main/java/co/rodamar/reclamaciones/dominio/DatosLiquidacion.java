package co.rodamar.reclamaciones.dominio;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;

/**
 * Todo lo que el liquidador necesita para decidir un aviso. No contiene datos personales.
 *
 * @param plan                       plan de la póliza
 * @param inicioVigencia             inicio de vigencia (incluido)
 * @param finVigencia                fin de vigencia (incluido)
 * @param valorAsegurado             valor asegurado del vehículo
 * @param valorComercial             valor comercial vigente del vehículo
 * @param amparo                     DANOS o HURTO
 * @param ocurrencia                 fecha y hora de ocurrencia en hora de Colombia
 * @param fechaAviso                 fecha en que el servicio recibió el aviso
 * @param valorReparacion            obligatorio en DANOS, nulo en HURTO
 * @param ocurrenciaPerdidaTotalPrevia ocurrencia de la primera pérdida total aprobada del vehículo, si existe
 */
public record DatosLiquidacion(
		Plan plan,
		LocalDate inicioVigencia,
		LocalDate finVigencia,
		long valorAsegurado,
		long valorComercial,
		Amparo amparo,
		LocalDateTime ocurrencia,
		LocalDate fechaAviso,
		Long valorReparacion,
		Optional<LocalDateTime> ocurrenciaPerdidaTotalPrevia) {

	public DatosLiquidacion {
		Objects.requireNonNull(plan, "plan");
		Objects.requireNonNull(inicioVigencia, "inicioVigencia");
		Objects.requireNonNull(finVigencia, "finVigencia");
		Objects.requireNonNull(amparo, "amparo");
		Objects.requireNonNull(ocurrencia, "ocurrencia");
		Objects.requireNonNull(fechaAviso, "fechaAviso");
		Objects.requireNonNull(ocurrenciaPerdidaTotalPrevia, "ocurrenciaPerdidaTotalPrevia");
		if (amparo == Amparo.DANOS && (valorReparacion == null || valorReparacion <= 0)) {
			throw new IllegalArgumentException("DANOS exige valorReparacion mayor que cero");
		}
	}
}
