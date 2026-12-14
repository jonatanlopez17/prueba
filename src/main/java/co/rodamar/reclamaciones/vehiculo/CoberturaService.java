package co.rodamar.reclamaciones.vehiculo;

import java.time.LocalDate;

import co.rodamar.reclamaciones.api.RecursoNoEncontradoException;
import co.rodamar.reclamaciones.dominio.Liquidador;
import co.rodamar.reclamaciones.poliza.Poliza;
import co.rodamar.reclamaciones.reclamacion.ReclamacionRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CoberturaService {

	private final VehiculoRepository vehiculos;
	private final ReclamacionRepository reclamaciones;

	public CoberturaService(VehiculoRepository vehiculos, ReclamacionRepository reclamaciones) {
		this.vehiculos = vehiculos;
		this.reclamaciones = reclamaciones;
	}

	/**
	 * La cobertura está terminada en la fecha si el vehículo tiene una pérdida total aprobada con
	 * ocurrencia en esa fecha o antes.
	 */
	@Transactional(readOnly = true)
	public CoberturaResponse consultar(String placa, LocalDate fecha) {
		Vehiculo v = vehiculos.buscarConPoliza(placa)
				.orElseThrow(() -> new RecursoNoEncontradoException("No existe un vehículo con la placa indicada"));
		Poliza p = v.getPoliza();
		boolean terminada = reclamaciones.primeraPerdidaTotalAprobada(placa)
				.map(ocurrencia -> !ocurrencia.toLocalDate().isAfter(fecha))
				.orElse(false);
		return new CoberturaResponse(v.getPlaca(), p.getId(), p.getPlan(), p.getInicioVigencia(),
				p.getFinVigencia(), v.getValorAsegurado(), v.getValorComercial(),
				Liquidador.umbralPerdidaTotal(v.getValorComercial()), terminada);
	}
}
