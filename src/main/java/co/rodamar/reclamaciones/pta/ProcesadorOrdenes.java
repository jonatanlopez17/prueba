package co.rodamar.reclamaciones.pta;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import co.rodamar.reclamaciones.dominio.EstadoOrden;
import co.rodamar.reclamaciones.pta.PtaContrato.OrdenPta;
import co.rodamar.reclamaciones.pta.PtaContrato.OrdenSolicitud;
import co.rodamar.reclamaciones.pta.PtaContrato.Taller;
import co.rodamar.reclamaciones.reclamacion.ReclamacionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Crea en la PTA las órdenes de las pérdidas parciales aprobadas (patrón bandeja de salida).
 *
 * <p>La radicación solo guarda la reclamación con estadoOrden=PENDIENTE y responde. Este procesador,
 * en la instancia líder, toma las pendientes y las envía respetando el límite de la PTA. Así
 * POST /reclamaciones no depende de la latencia de la PTA (p99 de 11 s contra un corte del canal de 6 s).
 *
 * <p>Cómo evita órdenes duplicadas (incidente HZN634 / TGW880):
 * <ol>
 * <li>Usa siempre el mismo numeroReclamacion para la misma reclamación.</li>
 * <li>Antes de cada POST marca la reclamación (orden_verificar_pta) en la base de datos.</li>
 * <li>Si está marcada, el siguiente intento consulta GET /ordenes?numeroReclamacion primero y, si la
 * orden existe en cualquier taller, la adopta en lugar de crear otra.</li>
 * <li>Tras un resultado incierto (corte, 5xx) no prueba otro taller en el mismo intento.</li>
 * </ol>
 */
@Component
public class ProcesadorOrdenes {

	private static final Logger log = LoggerFactory.getLogger(ProcesadorOrdenes.class);
	static final String BLOQUEO = "ordenes-pta";

	private final ReclamacionRepository reclamaciones;
	private final OrdenesTx tx;
	private final PtaPuerto pta;
	private final CacheTalleres talleres;
	private final BloqueoLider bloqueo;
	private final PtaProperties props;
	private final Clock reloj;

	private LocalDateTime pausadoHasta = LocalDateTime.MIN;

	public ProcesadorOrdenes(ReclamacionRepository reclamaciones, OrdenesTx tx, PtaPuerto pta,
			CacheTalleres talleres, BloqueoLider bloqueo, PtaProperties props, Clock reloj) {
		this.reclamaciones = reclamaciones;
		this.tx = tx;
		this.pta = pta;
		this.talleres = talleres;
		this.bloqueo = bloqueo;
		this.props = props;
		this.reloj = reloj;
	}

	/** Lo invoca el planificador en cada instancia; solo trabaja la que tiene el bloqueo. */
	@Scheduled(fixedDelayString = "${pta.procesador.intervalo}")
	public void ejecutar() {
		if (!props.procesador().habilitado() || LocalDateTime.now(reloj).isBefore(pausadoHasta)) {
			return;
		}
		if (bloqueo.adquirir(BLOQUEO, props.procesador().bloqueo())) {
			procesarLote();
		}
	}

	/** Procesa un lote de pendientes. Devuelve cuántas reclamaciones intentó. */
	public int procesarLote() {
		List<String> ids = reclamaciones.idsConOrden(EstadoOrden.PENDIENTE, LocalDateTime.now(reloj),
				PageRequest.of(0, props.procesador().lote()));
		int intentadas = 0;
		for (String id : ids) {
			// Renueva el bloqueo antes de cada orden; si lo perdió, otra instancia sigue.
			if (!bloqueo.adquirir(BLOQUEO, props.procesador().bloqueo())) {
				break;
			}
			Optional<OrdenPendiente> pendiente = tx.leer(id);
			if (pendiente.isEmpty()) {
				continue;
			}
			intentadas++;
			Optional<Duration> pausa = procesar(pendiente.get());
			if (pausa.isPresent()) {
				// La PTA no está disponible o pidió bajar el ritmo: no gastar intentos de las demás.
				pausadoHasta = LocalDateTime.now(reloj).plus(pausa.get());
				break;
			}
		}
		return intentadas;
	}

	/** Procesa una orden. Devuelve una pausa si el procesador debe detenerse un tiempo. */
	Optional<Duration> procesar(OrdenPendiente p) {
		try {
			if (p.verificarPta() && adoptarOrdenExistente(p)) {
				return Optional.empty();
			}

			List<Taller> candidatos = talleres.obtener(p.ciudad(), p.marca()).stream()
					.filter(t -> t.cupoDisponible() > 0)
					.toList();
			if (candidatos.isEmpty()) {
				revisionManual(p, "SIN_TALLER_CON_CUPO");
				return Optional.empty();
			}

			for (Taller taller : candidatos) {
				tx.marcarVerificacion(p.id());
				ResultadoOrden resultado = pta.crearOrden(new OrdenSolicitud(props.codigoAseguradora(),
						p.numeroReclamacion(), p.placa(), p.marca(), taller.codigoTaller(), p.valorAutorizado(),
						p.deducibleCliente(), p.celularContacto()));

				switch (resultado) {
					case ResultadoOrden.Creada c -> {
						tx.registrarCreada(p.id(), c.ordenId(), taller.codigoTaller());
						log.info("orden creada numeroReclamacion={} orden={} taller={}", p.numeroReclamacion(),
								c.ordenId(), taller.codigoTaller());
						return Optional.empty();
					}
					case ResultadoOrden.PlacaConOrdenAbierta abierta -> {
						// Puede ser nuestra (un intento anterior que sí se creó) o de otra reclamación.
						if (adoptarOrdenExistente(p)) {
							return Optional.empty();
						}
						log.info("placa con orden abierta de otra reclamacion numeroReclamacion={} taller={}",
								p.numeroReclamacion(), taller.codigoTaller());
					}
					case ResultadoOrden.Rechazada r when PtaContrato.TALLER_SIN_CUPO.equals(r.codigo())
							|| PtaContrato.MARCA_NO_ATENDIDA.equals(r.codigo()) -> {
						talleres.invalidar(p.ciudad(), p.marca());
					}
					case ResultadoOrden.Rechazada r -> {
						revisionManual(p, r.codigo());
						return Optional.empty();
					}
					case ResultadoOrden.Incierta i -> {
						reprogramar(p, i.motivo(), espera(p.intentos()), true);
						return Optional.empty();
					}
					case ResultadoOrden.NoProcesada np -> {
						return Optional.of(manejarFalla(p, np.falla()));
					}
				}
			}
			revisionManual(p, "SIN_TALLER_CON_CUPO");
			return Optional.empty();
		} catch (PtaException e) {
			return Optional.of(manejarFalla(p, e.getFalla()));
		}
	}

	private boolean adoptarOrdenExistente(OrdenPendiente p) {
		List<OrdenPta> existentes = pta.ordenesPorNumero(p.numeroReclamacion());
		if (existentes.isEmpty()) {
			return false;
		}
		OrdenPta orden = existentes.getFirst();
		if (existentes.size() > 1) {
			log.warn("varias ordenes con el mismo numero numeroReclamacion={} cantidad={}", p.numeroReclamacion(),
					existentes.size());
		}
		tx.registrarCreada(p.id(), orden.ordenId(), orden.codigoTaller());
		log.info("orden existente adoptada numeroReclamacion={} orden={} taller={}", p.numeroReclamacion(),
				orden.ordenId(), orden.codigoTaller());
		return true;
	}

	private Duration manejarFalla(OrdenPendiente p, FallaPta falla) {
		LocalDateTime ahora = LocalDateTime.now(reloj);
		return switch (falla) {
			case MANTENIMIENTO -> {
				Duration hastaFin = Duration.between(ahora, finMantenimiento(ahora));
				reprogramar(p, "MANTENIMIENTO", hastaFin, false);
				yield hastaFin;
			}
			case LIMITE_EXCEDIDO -> {
				reprogramar(p, "LIMITE_EXCEDIDO", Duration.ofSeconds(2), false);
				yield Duration.ofSeconds(2);
			}
			case NO_DISPONIBLE -> {
				reprogramar(p, "NO_DISPONIBLE", espera(p.intentos()), true);
				yield props.procesador().esperaBase();
			}
		};
	}

	private void reprogramar(OrdenPendiente p, String error, Duration espera, boolean contarIntento) {
		EstadoOrden estado = tx.reprogramar(p.id(), LocalDateTime.now(reloj).plus(espera), error, contarIntento);
		log.warn("orden reprogramada numeroReclamacion={} motivo={} espera_s={} estadoOrden={}",
				p.numeroReclamacion(), error, espera.toSeconds(), estado);
	}

	private void revisionManual(OrdenPendiente p, String motivo) {
		tx.enviarARevisionManual(p.id(), motivo);
		log.warn("orden a revision manual numeroReclamacion={} motivo={}", p.numeroReclamacion(), motivo);
	}

	/** Espera exponencial: base × 2^intentos, con tope. */
	Duration espera(int intentos) {
		Duration base = props.procesador().esperaBase();
		Duration espera = base.multipliedBy(1L << Math.min(intentos, 20));
		return espera.compareTo(props.procesador().esperaMaxima()) > 0 ? props.procesador().esperaMaxima() : espera;
	}

	/** Mantenimiento semanal: domingos de 00:00 a 04:00. Fuera de esa ventana, espera la base. */
	LocalDateTime finMantenimiento(LocalDateTime ahora) {
		if (ahora.getDayOfWeek() == DayOfWeek.SUNDAY && ahora.toLocalTime().isBefore(LocalTime.of(4, 0))) {
			return ahora.toLocalDate().atTime(4, 0);
		}
		return ahora.plus(props.procesador().esperaBase());
	}
}
