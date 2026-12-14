package co.rodamar.reclamaciones.vehiculo;

import java.time.LocalDate;

import co.rodamar.reclamaciones.dominio.Plan;

public record CoberturaResponse(
		String placa,
		String poliza,
		Plan plan,
		LocalDate vigenciaDesde,
		LocalDate vigenciaHasta,
		long valorAsegurado,
		long valorComercial,
		long umbralPerdidaTotal,
		boolean coberturaTerminada) {
}
