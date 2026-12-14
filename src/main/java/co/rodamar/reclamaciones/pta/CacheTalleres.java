package co.rodamar.reclamaciones.pta;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import co.rodamar.reclamaciones.pta.PtaContrato.Taller;

import org.springframework.stereotype.Component;

/**
 * Guarda por poco tiempo la lista de talleres por ciudad y marca. En un pico, consultar la lista
 * en cada orden duplicaría las llamadas a la PTA (límite de 2/s). Si un taller responde
 * TALLER_SIN_CUPO o MARCA_NO_ATENDIDA la entrada se descarta.
 */
@Component
public class CacheTalleres {

	private record Entrada(List<Taller> talleres, Instant vence) {
	}

	private final Map<String, Entrada> entradas = new ConcurrentHashMap<>();
	private final PtaPuerto pta;
	private final PtaProperties props;
	private final Clock reloj;

	public CacheTalleres(PtaPuerto pta, PtaProperties props, Clock reloj) {
		this.pta = pta;
		this.props = props;
		this.reloj = reloj;
	}

	public List<Taller> obtener(String ciudad, String marca) {
		String clave = ciudad + "|" + marca;
		Entrada e = entradas.get(clave);
		if (e != null && reloj.instant().isBefore(e.vence())) {
			return e.talleres();
		}
		List<Taller> talleres = List.copyOf(pta.talleres(ciudad, marca));
		entradas.put(clave, new Entrada(talleres, reloj.instant().plus(props.cacheTalleres())));
		return talleres;
	}

	public void invalidar(String ciudad, String marca) {
		entradas.remove(ciudad + "|" + marca);
	}

	public void limpiar() {
		entradas.clear();
	}
}
