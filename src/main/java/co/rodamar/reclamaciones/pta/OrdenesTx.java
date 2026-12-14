package co.rodamar.reclamaciones.pta;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

import co.rodamar.reclamaciones.dominio.EstadoOrden;
import co.rodamar.reclamaciones.reclamacion.Reclamacion;
import co.rodamar.reclamaciones.reclamacion.ReclamacionRepository;
import co.rodamar.reclamaciones.vehiculo.VehiculoRepository;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pasos transaccionales del procesador. Cada uno es una transacción corta: nunca se mantiene una
 * conexión a la base de datos abierta mientras se espera a la PTA.
 */
@Component
public class OrdenesTx {

	private final ReclamacionRepository reclamaciones;
	private final VehiculoRepository vehiculos;
	private final PtaProperties props;

	public OrdenesTx(ReclamacionRepository reclamaciones, VehiculoRepository vehiculos, PtaProperties props) {
		this.reclamaciones = reclamaciones;
		this.vehiculos = vehiculos;
		this.props = props;
	}

	@Transactional(readOnly = true)
	public Optional<OrdenPendiente> leer(String id) {
		return reclamaciones.findById(id)
				.filter(r -> r.getEstadoOrden() == EstadoOrden.PENDIENTE)
				.map(r -> new OrdenPendiente(r.getId(), r.getNumeroReclamacion(), r.getPlaca(),
						vehiculos.findById(r.getPlaca()).orElseThrow().getMarca(), normalizarCiudad(r.getCiudad()),
						r.getValorReparacion(), r.getDeducibleAplicado(), r.getCelularContacto(),
						r.isOrdenVerificarPta(), r.getOrdenIntentos()));
	}

	@Transactional
	public void marcarVerificacion(String id) {
		reclamacion(id).marcarVerificacionPta();
	}

	@Transactional
	public void registrarCreada(String id, String ordenId, String codigoTaller) {
		reclamacion(id).registrarOrdenCreada(ordenId, codigoTaller);
	}

	@Transactional
	public void enviarARevisionManual(String id, String motivo) {
		reclamacion(id).enviarARevisionManual(motivo);
	}

	/** Reprograma; si se agotan los intentos la orden pasa a REVISION_MANUAL. Devuelve el estado final. */
	@Transactional
	public EstadoOrden reprogramar(String id, LocalDateTime proximo, String error, boolean contarIntento) {
		Reclamacion r = reclamacion(id);
		r.reprogramarOrden(proximo, error, contarIntento);
		if (r.getOrdenIntentos() >= props.procesador().maxIntentos()) {
			r.enviarARevisionManual("REINTENTOS_AGOTADOS:" + error);
		}
		return r.getEstadoOrden();
	}

	private Reclamacion reclamacion(String id) {
		return reclamaciones.findById(id).orElseThrow();
	}

	/** "Bogotá" → "BOGOTA", como la PTA espera la ciudad. */
	static String normalizarCiudad(String ciudad) {
		return Normalizer.normalize(ciudad == null ? "" : ciudad.trim(), Normalizer.Form.NFD)
				.replaceAll("\\p{M}", "")
				.toUpperCase(Locale.ROOT);
	}
}
