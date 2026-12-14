package co.rodamar.reclamaciones.reclamacion;

import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/reclamaciones")
public class ReclamacionController {

	static final String ENCABEZADO_REPETIDA = "Idempotent-Replayed";

	private final ReclamacionService servicio;

	public ReclamacionController(ReclamacionService servicio) {
		this.servicio = servicio;
	}

	@PostMapping
	public ResponseEntity<ReclamacionResponse> radicar(@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			@Valid @RequestBody SolicitudReclamacion solicitud) {
		ReclamacionService.Registro registro;
		try {
			registro = servicio.registrar(idempotencyKey, solicitud);
		} catch (DataIntegrityViolationException carrera) {
			// Dos instancias recibieron el mismo aviso a la vez: la restricción única de
			// idempotency_key deja pasar solo una; la otra devuelve el resultado ganador.
			registro = servicio.buscarPorIdempotencia(idempotencyKey, servicio.huella(solicitud))
					.map(r -> new ReclamacionService.Registro(r, true))
					.orElseThrow(() -> carrera);
		}
		return ResponseEntity.status(HttpStatus.CREATED)
				.header(ENCABEZADO_REPETIDA, String.valueOf(registro.repetida()))
				.body(ReclamacionResponse.de(registro.reclamacion()));
	}

	@GetMapping("/{id}")
	public ReclamacionResponse consultar(@PathVariable String id) {
		return ReclamacionResponse.de(servicio.consultar(id));
	}
}
