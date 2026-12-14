package co.rodamar.reclamaciones.pta;

import java.util.List;

import co.rodamar.reclamaciones.pta.PtaContrato.OrdenPta;
import co.rodamar.reclamaciones.pta.PtaContrato.OrdenSolicitud;
import co.rodamar.reclamaciones.pta.PtaContrato.Taller;

/**
 * Operaciones que el servicio necesita de la PTA. Es el único punto de contacto con el sistema
 * externo: la implementación HTTP real y los dobles de prueba lo implementan.
 */
public interface PtaPuerto {

	/** Talleres que atienden la marca en la ciudad, ordenados por cupo de mayor a menor. */
	List<Taller> talleres(String ciudad, String marca);

	ResultadoOrden crearOrden(OrdenSolicitud solicitud);

	/** Órdenes con ese número en cualquier taller (últimos 90 días). */
	List<OrdenPta> ordenesPorNumero(String numeroReclamacion);
}
