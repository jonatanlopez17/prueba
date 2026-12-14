package co.rodamar.reclamaciones.reclamacion;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.UUID;

import co.rodamar.reclamaciones.api.IdempotenciaConflictoException;
import co.rodamar.reclamaciones.api.RecursoNoEncontradoException;
import co.rodamar.reclamaciones.api.SolicitudInvalidaException;
import co.rodamar.reclamaciones.config.RelojConfig;
import co.rodamar.reclamaciones.dominio.DatosLiquidacion;
import co.rodamar.reclamaciones.dominio.Liquidacion;
import co.rodamar.reclamaciones.dominio.Liquidador;
import co.rodamar.reclamaciones.poliza.Poliza;
import co.rodamar.reclamaciones.vehiculo.Vehiculo;
import co.rodamar.reclamaciones.vehiculo.VehiculoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReclamacionService {

	private static final Logger log = LoggerFactory.getLogger(ReclamacionService.class);

	private final ReclamacionRepository reclamaciones;
	private final VehiculoRepository vehiculos;
	private final Liquidador liquidador;
	private final HuellaSolicitud huellas;
	private final Clock reloj;

	public ReclamacionService(ReclamacionRepository reclamaciones, VehiculoRepository vehiculos,
			Liquidador liquidador, HuellaSolicitud huellas, Clock reloj) {
		this.reclamaciones = reclamaciones;
		this.vehiculos = vehiculos;
		this.liquidador = liquidador;
		this.huellas = huellas;
		this.reloj = reloj;
	}

	public record Registro(Reclamacion reclamacion, boolean repetida) {
	}

	/**
	 * Radica y liquida un aviso. Si el Idempotency-Key ya fue usado devuelve la reclamación
	 * existente sin volver a liquidar.
	 */
	@Transactional
	public Registro registrar(UUID idempotencyKey, SolicitudReclamacion solicitud) {
		String huella = huellas.de(solicitud);
		Optional<Reclamacion> existente = buscarPorIdempotencia(idempotencyKey, huella);
		if (existente.isPresent()) {
			return new Registro(existente.get(), true);
		}

		LocalDateTime ocurrencia = parsearOcurrencia(solicitud.ocurrencia());
		LocalDateTime ahora = LocalDateTime.now(reloj);
		if (ocurrencia.isAfter(ahora)) {
			throw new SolicitudInvalidaException("ocurrencia no puede ser posterior a la fecha de aviso");
		}

		Vehiculo vehiculo = vehiculos.bloquearPorPlaca(solicitud.placa())
				.orElseThrow(() -> new RecursoNoEncontradoException("No existe un vehículo con la placa indicada"));
		Poliza poliza = vehiculo.getPoliza();
		LocalDate fechaAviso = ahora.toLocalDate();

		Liquidacion liquidacion = liquidador.liquidar(new DatosLiquidacion(poliza.getPlan(),
				poliza.getInicioVigencia(), poliza.getFinVigencia(), vehiculo.getValorAsegurado(),
				vehiculo.getValorComercial(), solicitud.amparo(), ocurrencia, fechaAviso,
				solicitud.valorReparacion(), reclamaciones.primeraPerdidaTotalAprobada(vehiculo.getPlaca())));

		var conductor = solicitud.conductor();
		var aviso = new Reclamacion.Aviso(solicitud.amparo(), ocurrencia, solicitud.ciudad(),
				solicitud.valorReparacion(), solicitud.descripcion(), solicitud.celularContacto(),
				conductor == null ? null : conductor.tipoDocumento(),
				conductor == null ? null : conductor.documento(),
				conductor == null ? null : conductor.nombre());

		Reclamacion reclamacion = Reclamacion.nueva(formatearNumero(reclamaciones.siguienteNumero()),
				idempotencyKey, vehiculo.getPlaca(), poliza.getId(), fechaAviso, aviso, liquidacion, huella,
				reloj.instant());
		reclamaciones.saveAndFlush(reclamacion);

		log.info("reclamacion radicada numero={} placa={} poliza={} estado={} motivo={} tipoPerdida={} estadoOrden={}",
				reclamacion.getNumeroReclamacion(), reclamacion.getPlaca(), reclamacion.getPolizaId(),
				reclamacion.getEstado(), reclamacion.getMotivoRechazo(), reclamacion.getTipoPerdida(),
				reclamacion.getEstadoOrden());
		return new Registro(reclamacion, false);
	}

	/**
	 * Reclamación ya radicada con esta clave. Si la huella no coincide, el canal reutilizó la clave
	 * con otro aviso: se rechaza en lugar de devolver una reclamación ajena.
	 */
	@Transactional(readOnly = true)
	public Optional<Reclamacion> buscarPorIdempotencia(UUID idempotencyKey, String huella) {
		Optional<Reclamacion> existente = reclamaciones.findByIdempotencyKey(idempotencyKey);
		existente.ifPresent(r -> {
			if (r.getSolicitudHash() != null && !r.getSolicitudHash().equals(huella)) {
				throw new IdempotenciaConflictoException();
			}
		});
		return existente;
	}

	public String huella(SolicitudReclamacion solicitud) {
		return huellas.de(solicitud);
	}

	@Transactional(readOnly = true)
	public Reclamacion consultar(String id) {
		return reclamaciones.findById(id)
				.orElseThrow(() -> new RecursoNoEncontradoException("No existe la reclamación indicada"));
	}

	/** Número de negocio: "RDM" + 9 dígitos (exigido por la PTA). */
	static String formatearNumero(long secuencia) {
		if (secuencia < 0 || secuencia > 999_999_999L) {
			throw new IllegalStateException("Secuencia de número de reclamación agotada");
		}
		return "RDM%09d".formatted(secuencia);
	}

	/**
	 * Acepta ISO 8601 con desplazamiento (se convierte a hora de Colombia) o sin él
	 * (se asume hora de Colombia).
	 */
	static LocalDateTime parsearOcurrencia(String valor) {
		try {
			return OffsetDateTime.parse(valor).atZoneSameInstant(RelojConfig.ZONA_COLOMBIA).toLocalDateTime();
		} catch (DateTimeParseException conDesplazamiento) {
			try {
				return LocalDateTime.parse(valor);
			} catch (DateTimeException sinDesplazamiento) {
				throw new SolicitudInvalidaException("ocurrencia debe ser fecha y hora ISO 8601, p. ej. 2026-11-12T15:40:00-05:00");
			}
		}
	}
}
