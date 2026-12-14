package co.rodamar.reclamaciones.ptasimulador;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import co.rodamar.reclamaciones.pta.PtaContrato;
import co.rodamar.reclamaciones.pta.PtaContrato.OrdenPta;
import co.rodamar.reclamaciones.pta.PtaContrato.OrdenSolicitud;
import co.rodamar.reclamaciones.pta.PtaContrato.Taller;

/**
 * Estado y reglas del simulador: talleres con cupo, órdenes en memoria, tokens, límite de tasa,
 * latencia, errores y mantenimiento. Las pruebas pueden forzar escenarios con los métodos "forzar*".
 */
public class SimuladorPta {

	public record Resultado(int status, Object cuerpo) {
	}

	private record TallerEstado(String codigo, String nombre, String ciudad, List<String> marcas, AtomicInteger cupo) {
	}

	private final SimuladorProperties props;
	private final Clock reloj;
	private final Random aleatorio;

	private final Map<String, TallerEstado> talleres = new ConcurrentHashMap<>();
	private final List<OrdenPta> ordenes = new ArrayList<>();
	private final Map<String, LocalDateTime> tokens = new ConcurrentHashMap<>();
	private final AtomicLong segundoActual = new AtomicLong();
	private final AtomicInteger solicitudesEnSegundo = new AtomicInteger();
	private final AtomicLong secuenciaOrden = new AtomicLong(2_300_000);

	// Escenarios forzados por las pruebas
	private final AtomicInteger erroresForzados = new AtomicInteger();
	private volatile boolean errorForzadoTrasCrear;
	private volatile Duration latenciaForzada;
	private volatile boolean mantenimientoForzado;

	public SimuladorPta(SimuladorProperties props, Clock reloj, Random aleatorio) {
		this.props = props;
		this.reloj = reloj;
		this.aleatorio = aleatorio;
		reiniciar();
	}

	public synchronized void reiniciar() {
		talleres.clear();
		for (var t : props.talleres()) {
			talleres.put(t.codigo(), new TallerEstado(t.codigo(), t.nombre(), t.ciudad(), t.marcas(), new AtomicInteger(t.cupo())));
		}
		ordenes.clear();
		tokens.clear();
		erroresForzados.set(0);
		latenciaForzada = null;
		mantenimientoForzado = false;
	}

	// --- Control para pruebas y demostraciones ---

	/** Las próximas n solicitudes POST /ordenes responden 503; si trasCrear, la orden queda creada igual. */
	public void forzarErrores(int n, boolean trasCrear) {
		erroresForzados.set(n);
		errorForzadoTrasCrear = trasCrear;
	}

	public void forzarLatencia(Duration latencia) {
		latenciaForzada = latencia;
	}

	public void forzarMantenimiento(boolean activo) {
		mantenimientoForzado = activo;
	}

	public synchronized List<OrdenPta> ordenes() {
		return List.copyOf(ordenes);
	}

	public int cupo(String codigoTaller) {
		return talleres.get(codigoTaller).cupo().get();
	}

	// --- Comprobaciones comunes ---

	/** Latencia, límite de tasa y mantenimiento. Devuelve un error o null si la solicitud sigue. */
	public Resultado antesDeAtender() {
		esperarLatencia();
		if (excedeLimite()) {
			return new Resultado(429, new PtaContrato.ErrorPta(PtaContrato.LIMITE_EXCEDIDO, null));
		}
		if (enMantenimiento()) {
			return new Resultado(503, new PtaContrato.ErrorPta(PtaContrato.MANTENIMIENTO, null));
		}
		return null;
	}

	public boolean tokenValido(String encabezado) {
		if (encabezado == null || !encabezado.startsWith("Bearer ")) {
			return false;
		}
		LocalDateTime vence = tokens.get(encabezado.substring(7));
		return vence != null && LocalDateTime.now(reloj).isBefore(vence);
	}

	// --- Operaciones del contrato ---

	public Resultado token(String clientId, String clientSecret) {
		if (!props.clientId().equals(clientId) || !props.clientSecret().equals(clientSecret)) {
			return new Resultado(401, new PtaContrato.ErrorPta("CREDENCIALES_INVALIDAS", null));
		}
		String token = UUID.randomUUID().toString();
		tokens.put(token, LocalDateTime.now(reloj).plusSeconds(900));
		return new Resultado(200, new PtaContrato.TokenRespuesta(token, 900));
	}

	public List<Taller> talleres(String ciudad, String marca) {
		return talleres.values().stream()
				.filter(t -> t.ciudad().equalsIgnoreCase(ciudad) && t.marcas().contains(marca))
				.map(t -> new Taller(t.codigo(), t.nombre(), t.cupo().get()))
				.sorted(Comparator.comparingInt(Taller::cupoDisponible).reversed())
				.toList();
	}

	public synchronized Resultado crearOrden(OrdenSolicitud s) {
		if (s.valorAutorizado() <= 0 || s.deducibleCliente() < 0) {
			return error(422, PtaContrato.VALOR_INVALIDO);
		}
		TallerEstado taller = talleres.get(s.codigoTaller());
		if (taller == null || !taller.marcas().contains(s.marca())) {
			return error(422, PtaContrato.MARCA_NO_ATENDIDA);
		}
		var abierta = ordenes.stream()
				.filter(o -> o.placa().equals(s.placa()) && o.codigoTaller().equals(s.codigoTaller()) && "ABIERTA".equals(o.estado()))
				.findFirst();
		if (abierta.isPresent()) {
			return new Resultado(409, new PtaContrato.ErrorPta(PtaContrato.PLACA_CON_ORDEN_ABIERTA, abierta.get().ordenId()));
		}

		boolean falla = erroresForzados.getAndUpdate(n -> Math.max(0, n - 1)) > 0
				|| aleatorio.nextDouble() < props.probabilidadError();
		boolean fallaTrasCrear = falla && (errorForzadoTrasCrear || aleatorio.nextDouble() < props.probabilidadErrorTrasCrear());
		if (falla && !fallaTrasCrear) {
			return error(503, "NO_DISPONIBLE");
		}
		if (taller.cupo().get() <= 0) {
			return error(422, PtaContrato.TALLER_SIN_CUPO);
		}
		taller.cupo().decrementAndGet();
		String ordenId = "OT-" + secuenciaOrden.incrementAndGet();
		ordenes.add(new OrdenPta(ordenId, s.numeroReclamacion(), s.placa(), s.codigoTaller(), "ABIERTA"));
		if (fallaTrasCrear) {
			// La orden quedó creada pero quien llama recibe 503 (comportamiento real de la PTA).
			return error(503, "NO_DISPONIBLE");
		}
		return new Resultado(201, new PtaContrato.OrdenCreada(ordenId, LocalDate.now(reloj).plusDays(2)));
	}

	public synchronized List<OrdenPta> ordenesPorNumero(String numeroReclamacion) {
		return ordenes.stream().filter(o -> o.numeroReclamacion().equals(numeroReclamacion)).toList();
	}

	private static Resultado error(int status, String codigo) {
		return new Resultado(status, new PtaContrato.ErrorPta(codigo, null));
	}

	private void esperarLatencia() {
		Duration latencia = latenciaForzada;
		if (latencia == null) {
			if (aleatorio.nextDouble() < props.probabilidadLenta()) {
				latencia = props.latenciaLenta();
			} else {
				long min = props.latenciaMinima().toMillis();
				long max = Math.max(min, props.latenciaMaxima().toMillis());
				latencia = Duration.ofMillis(min + (max == min ? 0 : aleatorio.nextLong(max - min)));
			}
		}
		if (!latencia.isZero()) {
			try {
				Thread.sleep(latencia);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private boolean excedeLimite() {
		long segundo = System.currentTimeMillis() / 1000;
		if (segundoActual.getAndSet(segundo) != segundo) {
			solicitudesEnSegundo.set(0);
		}
		return solicitudesEnSegundo.incrementAndGet() > props.limitePorSegundo();
	}

	private boolean enMantenimiento() {
		if (mantenimientoForzado) {
			return true;
		}
		LocalDateTime ahora = LocalDateTime.now(reloj);
		return props.mantenimientoDominical() && ahora.getDayOfWeek() == DayOfWeek.SUNDAY && ahora.getHour() < 4;
	}
}
