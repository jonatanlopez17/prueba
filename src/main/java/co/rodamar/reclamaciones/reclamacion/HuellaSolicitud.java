package co.rodamar.reclamaciones.reclamacion;

import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import co.rodamar.reclamaciones.seguridad.Cifrador;

import org.springframework.stereotype.Component;

/**
 * Huella (HMAC-SHA256) de los campos de un aviso. Permite detectar que un Idempotency-Key se
 * reutilizó con otro cuerpo sin guardar el cuerpo original en claro.
 */
@Component
public class HuellaSolicitud {

	private static final String SEPARADOR = "\u001F";

	private final Cifrador cifrador;

	public HuellaSolicitud(Cifrador cifrador) {
		this.cifrador = cifrador;
	}

	public String de(SolicitudReclamacion s) {
		var c = s.conductor();
		String canonica = Stream.of(s.placa(), s.amparo(), s.ocurrencia(), s.ciudad(), s.valorReparacion(),
				s.descripcion(), s.celularContacto(), c == null ? null : c.tipoDocumento(),
				c == null ? null : c.documento(), c == null ? null : c.nombre())
				.map(v -> Objects.toString(v, ""))
				.collect(Collectors.joining(SEPARADOR));
		return cifrador.huella(canonica);
	}
}
