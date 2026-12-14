package co.rodamar.reclamaciones.ptasimulador;

import java.util.List;

import co.rodamar.reclamaciones.pta.PtaContrato;
import co.rodamar.reclamaciones.pta.PtaContrato.OrdenSolicitud;
import co.rodamar.reclamaciones.pta.PtaContrato.TokenSolicitud;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints del simulador de la PTA, con las rutas y respuestas del contrato de la sección 4.2. */
@RestController
@ConditionalOnBooleanProperty("pta-simulador.habilitado")
public class SimuladorPtaController {

	private static final String PATRON_NUMERO = "^RDM\\d{9}$";
	private static final String PATRON_CELULAR = "^\\d{10}$";

	private final SimuladorPta simulador;

	public SimuladorPtaController(SimuladorPta simulador) {
		this.simulador = simulador;
	}

	@PostMapping(PtaContrato.RUTA_TOKEN)
	public ResponseEntity<Object> token(@RequestBody TokenSolicitud solicitud) {
		var previo = simulador.antesDeAtender();
		if (previo != null) {
			return responder(previo);
		}
		return responder(simulador.token(solicitud.clientId(), solicitud.clientSecret()));
	}

	@GetMapping(PtaContrato.RUTA_TALLERES)
	public ResponseEntity<Object> talleres(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth,
			@RequestParam String ciudad, @RequestParam String marca) {
		var previo = verificar(auth);
		return previo != null ? previo : ResponseEntity.ok(simulador.talleres(ciudad, marca));
	}

	@PostMapping(PtaContrato.RUTA_ORDENES)
	public ResponseEntity<Object> crearOrden(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth,
			@RequestBody OrdenSolicitud solicitud) {
		var previo = verificar(auth);
		if (previo != null) {
			return previo;
		}
		if (!"RDM01".equals(solicitud.codigoAseguradora()) || solicitud.numeroReclamacion() == null
				|| !solicitud.numeroReclamacion().matches(PATRON_NUMERO) || solicitud.placa() == null
				|| solicitud.marca() == null || solicitud.codigoTaller() == null || solicitud.celularContacto() == null
				|| !solicitud.celularContacto().matches(PATRON_CELULAR)) {
			return ResponseEntity.badRequest().body(new PtaContrato.ErrorPta("SOLICITUD_INVALIDA", null));
		}
		return responder(simulador.crearOrden(solicitud));
	}

	@GetMapping(PtaContrato.RUTA_ORDENES)
	public ResponseEntity<Object> ordenes(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth,
			@RequestParam String numeroReclamacion) {
		var previo = verificar(auth);
		return previo != null ? previo : ResponseEntity.ok(List.copyOf(simulador.ordenesPorNumero(numeroReclamacion)));
	}

	private ResponseEntity<Object> verificar(String auth) {
		var previo = simulador.antesDeAtender();
		if (previo != null) {
			return responder(previo);
		}
		if (!simulador.tokenValido(auth)) {
			return ResponseEntity.status(401).body(new PtaContrato.ErrorPta("TOKEN_INVALIDO", null));
		}
		return null;
	}

	private static ResponseEntity<Object> responder(SimuladorPta.Resultado r) {
		return ResponseEntity.status(r.status()).body(r.cuerpo());
	}
}
