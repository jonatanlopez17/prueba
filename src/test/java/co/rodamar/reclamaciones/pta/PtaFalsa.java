package co.rodamar.reclamaciones.pta;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import co.rodamar.reclamaciones.pta.PtaContrato.OrdenPta;
import co.rodamar.reclamaciones.pta.PtaContrato.OrdenSolicitud;
import co.rodamar.reclamaciones.pta.PtaContrato.Taller;

/** Doble de la PTA en memoria con un guion de respuestas para POST /ordenes. */
public class PtaFalsa implements PtaPuerto {

	public final Map<String, List<Taller>> talleres = new HashMap<>();
	public final List<OrdenPta> ordenes = new ArrayList<>();
	public final List<OrdenSolicitud> enviadas = new ArrayList<>();
	public final Deque<Function<OrdenSolicitud, ResultadoOrden>> guion = new ArrayDeque<>();
	public RuntimeException fallaTalleres;
	public int consultasTalleres;
	public int consultasOrdenes;

	public void reiniciar() {
		talleres.clear();
		ordenes.clear();
		enviadas.clear();
		guion.clear();
		fallaTalleres = null;
		consultasTalleres = 0;
		consultasOrdenes = 0;
	}

	/** Crea la orden como lo haría la PTA y devuelve 201. */
	public ResultadoOrden crear(OrdenSolicitud s) {
		String id = "OT-" + (ordenes.size() + 1);
		ordenes.add(new OrdenPta(id, s.numeroReclamacion(), s.placa(), s.codigoTaller(), "ABIERTA"));
		return new ResultadoOrden.Creada(id);
	}

	@Override
	public List<Taller> talleres(String ciudad, String marca) {
		consultasTalleres++;
		if (fallaTalleres != null) {
			throw fallaTalleres;
		}
		return talleres.getOrDefault(ciudad + "|" + marca, List.of());
	}

	@Override
	public ResultadoOrden crearOrden(OrdenSolicitud s) {
		enviadas.add(s);
		Function<OrdenSolicitud, ResultadoOrden> paso = guion.poll();
		return paso != null ? paso.apply(s) : crear(s);
	}

	@Override
	public List<OrdenPta> ordenesPorNumero(String numeroReclamacion) {
		consultasOrdenes++;
		return ordenes.stream().filter(o -> o.numeroReclamacion().equals(numeroReclamacion)).toList();
	}
}
