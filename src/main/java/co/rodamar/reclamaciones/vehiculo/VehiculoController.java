package co.rodamar.reclamaciones.vehiculo;

import java.time.Clock;
import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/vehiculos")
public class VehiculoController {

	private final CoberturaService servicio;
	private final Clock reloj;

	public VehiculoController(CoberturaService servicio, Clock reloj) {
		this.servicio = servicio;
		this.reloj = reloj;
	}

	/** Si no se envía fecha se usa la fecha actual en Colombia. */
	@GetMapping("/{placa}/cobertura")
	public CoberturaResponse cobertura(@PathVariable String placa,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha) {
		return servicio.consultar(placa, fecha != null ? fecha : LocalDate.now(reloj));
	}
}
