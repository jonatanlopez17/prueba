package co.rodamar.reclamaciones.carga;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Prueba de carga ligera de POST /reclamaciones (requisito: p95 ≤ 800 ms con 300 solicitudes/min).
 *
 * <p>Reproduce las condiciones del incidente: una póliza de flota con 11.400 vehículos y 1.214.000
 * reclamaciones aprobadas, todos los avisos de esa póliza, simulador de la PTA con latencia real y el
 * procesador de órdenes trabajando a la vez. Modelo de carga abierto (tasa fija, no espera respuestas),
 * cliente con corte a los 6 s como los canales y un 3 % de reenvíos con el mismo Idempotency-Key.
 *
 * <p>No corre con "mvnw test": se ejecuta con {@code .\mvnw.cmd test -Pcarga}.
 * El resultado queda en target/carga/resultado-carga.md.
 */
@Tag("carga")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@ActiveProfiles({ "test", "carga" })
class CargaRadicacionTest {

	static final String URL = "http://localhost:18090/reclamaciones";
	static final int VEHICULOS = 11_400;
	static final int HISTORICO = Integer.getInteger("carga.historico", 1_214_000);
	static final String DOCUMENTO_CIFRADO = "v1:SQe1NdcpOQi5X4CjaNI4QK4Csb5t7xQfxmwdmmBeimG7ldLL";

	record Fase(String nombre, int porMinuto, Duration duracion, boolean medir) {
	}

	record Muestra(long latenciaMs, int status) {
	}

	@Autowired
	JdbcTemplate jdbc;

	final HttpClient http = HttpClient.newBuilder().executor(Executors.newVirtualThreadPerTaskExecutor())
			.connectTimeout(Duration.ofSeconds(2)).build();
	final List<String[]> enviados = Collections.synchronizedList(new ArrayList<>());

	@Test
	void p95BajoElPresupuestoCon300AvisosPorMinuto() throws Exception {
		long inicioDatos = System.nanoTime();
		cargarDatos();
		long segundosDatos = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - inicioDatos);

		List<Fase> fases = List.of(
				new Fase("calentamiento", 300, Duration.ofSeconds(20), false),
				new Fase("objetivo 300/min", 300, Duration.ofSeconds(60), true),
				new Fase("doble del pico 600/min", 600, Duration.ofSeconds(30), true));

		StringBuilder informe = new StringBuilder();
		informe.append("# Resultado de la prueba de carga — POST /reclamaciones\n\n");
		informe.append(condiciones(segundosDatos));
		informe.append(compararConsultas());
		informe.append("\n| Fase | Solicitudes | p50 ms | p95 ms | p99 ms | máx ms | 201 | otros | cortes 6 s |\n");
		informe.append("|---|---|---|---|---|---|---|---|---|\n");

		Map<String, List<Muestra>> resultados = new ConcurrentHashMap<>();
		for (Fase fase : fases) {
			List<Muestra> muestras = ejecutar(fase);
			resultados.put(fase.nombre(), muestras);
			if (fase.medir()) {
				informe.append(fila(fase, muestras));
			}
		}

		Map<String, Object> ordenes = jdbc.queryForMap("""
				SELECT SUM(CASE WHEN estado_orden = 'CREADA' THEN 1 ELSE 0 END) AS creadas,
				       SUM(CASE WHEN estado_orden = 'PENDIENTE' THEN 1 ELSE 0 END) AS pendientes,
				       SUM(CASE WHEN estado_orden = 'REVISION_MANUAL' THEN 1 ELSE 0 END) AS revision
				FROM reclamacion WHERE idempotency_key IS NOT NULL""");
		informe.append("\nÓrdenes en la PTA al terminar (procesador en segundo plano, límite 2 solicitudes/s): ")
				.append(ordenes.get("creadas")).append(" creadas, ")
				.append(ordenes.get("pendientes")).append(" pendientes, ")
				.append(ordenes.get("revision")).append(" en revisión manual.\n");

		Path archivo = Path.of("target", "carga", "resultado-carga.md");
		Files.createDirectories(archivo.getParent());
		Files.writeString(archivo, informe);
		System.out.println(informe);

		List<Muestra> objetivo = resultados.get("objetivo 300/min");
		assertThat(percentil(objetivo, 95)).as("p95 a 300/min").isLessThanOrEqualTo(800);
		assertThat(objetivo).as("todas las respuestas 201").allMatch(m -> m.status() == 201);
	}

	private List<Muestra> ejecutar(Fase fase) throws InterruptedException {
		Queue<Muestra> muestras = new ConcurrentLinkedQueue<>();
		ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor();
		ScheduledExecutorService reloj = Executors.newSingleThreadScheduledExecutor();
		long intervaloMicros = 60_000_000L / fase.porMinuto();
		int total = (int) (fase.duracion().toSeconds() * fase.porMinuto() / 60);
		AtomicInteger lanzadas = new AtomicInteger();
		reloj.scheduleAtFixedRate(() -> {
			if (lanzadas.incrementAndGet() <= total) {
				hilos.submit(() -> muestras.add(enviar()));
			}
		}, 0, intervaloMicros, TimeUnit.MICROSECONDS);
		while (lanzadas.get() < total) {
			Thread.sleep(100);
		}
		reloj.shutdownNow();
		hilos.shutdown();
		hilos.awaitTermination(30, TimeUnit.SECONDS);
		return new ArrayList<>(muestras);
	}

	private Muestra enviar() {
		ThreadLocalRandom azar = ThreadLocalRandom.current();
		String clave;
		String cuerpo;
		if (azar.nextInt(100) < 3 && !enviados.isEmpty()) {
			String[] previo = enviados.get(azar.nextInt(enviados.size()));
			clave = previo[0];
			cuerpo = previo[1];
		} else {
			clave = UUID.randomUUID().toString();
			cuerpo = cuerpoAleatorio(azar);
			enviados.add(new String[] { clave, cuerpo });
		}
		HttpRequest solicitud = HttpRequest.newBuilder(URI.create(URL))
				.timeout(Duration.ofSeconds(6))
				.header("Authorization", "Bearer token-prueba-app")
				.header("Idempotency-Key", clave)
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(cuerpo))
				.build();
		long inicio = System.nanoTime();
		int status;
		try {
			status = http.send(solicitud, HttpResponse.BodyHandlers.discarding()).statusCode();
		} catch (HttpTimeoutException e) {
			status = -1;
		} catch (IOException e) {
			status = -2;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			status = -2;
		}
		return new Muestra(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio), status);
	}

	private static String cuerpoAleatorio(ThreadLocalRandom azar) {
		String placa = placa(azar.nextInt(VEHICULOS));
		String ocurrencia = LocalDateTime.now(ZoneId.of("America/Bogota")).minusMinutes(azar.nextInt(30, 600))
				.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
		int tipo = azar.nextInt(100);
		if (tipo < 10) {
			return """
					{"placa":"%s","amparo":"HURTO","ocurrencia":"%s","ciudad":"BOGOTA","celularContacto":"3204417756"}"""
					.formatted(placa, ocurrencia);
		}
		long valor = tipo < 20 ? 45_000_000L : azar.nextLong(800_000, 9_000_000);
		return """
				{"placa":"%s","amparo":"DANOS","ocurrencia":"%s","ciudad":"BOGOTA","valorReparacion":%d,
				 "descripcion":"granizo en capó, techo y panorámico","celularContacto":"3204417756",
				 "conductor":{"tipoDocumento":"CC","documento":"79884123","nombre":"Conductor de prueba"}}"""
				.formatted(placa, ocurrencia, valor);
	}

	/** TAZ000..TLZ399: 11.400 placas válidas (3 letras + 3 dígitos). */
	static String placa(int i) {
		return "T" + (char) ('A' + i / 1000) + "Z" + String.format(Locale.ROOT, "%03d", i % 1000);
	}

	private void cargarDatos() {
		LocalDate hoy = LocalDate.now(ZoneId.of("America/Bogota"));
		jdbc.update("INSERT INTO poliza (id, plan, tipo, tomador, inicio_vigencia, fin_vigencia) VALUES "
				+ "('POL-F-CARGA', 'TOTAL', 'FLOTA', 'Flota de prueba de carga', ?, ?)",
				java.sql.Date.valueOf(hoy.minusMonths(6)), java.sql.Date.valueOf(hoy.plusMonths(6)));
		String placa = "'T' || CHAR(65 + CAST(X / 1000 AS INT)) || 'Z' || LPAD(CAST(MOD(X, 1000) AS VARCHAR), 3, '0')";
		jdbc.update("INSERT INTO vehiculo (placa, poliza_id, marca, linea, modelo, ciudad_circulacion, tipo_documento, "
				+ "documento_propietario, valor_asegurado, valor_comercial) SELECT " + placa
				+ ", 'POL-F-CARGA', 'HYUNDAI', 'Grand i10 Taxi', 2021, 'Bogotá', 'CC', '" + DOCUMENTO_CIFRADO
				+ "', 52000000, 49800000 FROM SYSTEM_RANGE(0, " + (VEHICULOS - 1) + ") AS r(X)");
		// Historial de la flota: pérdidas parciales aprobadas desde 2017, como POL-F-7001.
		String placaHistorico = placa.replace("X", "MOD(X, " + VEHICULOS + ")");
		jdbc.update("INSERT INTO reclamacion (id, numero_reclamacion, placa, poliza_id, ocurrencia, fecha_aviso, amparo, "
				+ "valor_reparacion, tipo_perdida, deducible_aplicado, indemnizacion, aviso_extemporaneo, estado, "
				+ "estado_orden, creado_en) SELECT 'H-' || X, 'RDM1' || LPAD(CAST(X AS VARCHAR), 8, '0'), "
				+ placaHistorico + ", 'POL-F-CARGA', DATEADD('MINUTE', X, TIMESTAMP '2017-01-01 00:00:00'), "
				+ "CAST(DATEADD('MINUTE', X, TIMESTAMP '2017-01-01 00:00:00') AS DATE), 'DANOS', 3000000, 'PARCIAL', "
				+ "1000000, 2000000, FALSE, 'APROBADO', 'CREADA', CURRENT_TIMESTAMP FROM SYSTEM_RANGE(1, " + HISTORICO + ") AS r(X)");
	}

	/**
	 * Mide, sobre los mismos datos, la consulta que hacía reclamaciones-legacy 4.2.0 en cada aviso
	 * (traer todas las indemnizaciones aprobadas de la póliza) frente a la que hace este servicio.
	 */
	private String compararConsultas() {
		long[] filas = { 0 };
		long[] suma = { 0 };
		long t0 = System.nanoTime();
		jdbc.query("SELECT indemnizacion FROM reclamacion WHERE poliza_id = ? AND estado = 'APROBADO'", rs -> {
			filas[0]++;
			suma[0] += rs.getLong(1);
		}, "POL-F-CARGA");
		long msLegacy = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);

		long t1 = System.nanoTime();
		int repeticiones = 1000;
		for (int i = 0; i < repeticiones; i++) {
			jdbc.queryForObject("SELECT MIN(ocurrencia) FROM reclamacion WHERE placa = ? AND tipo_perdida = 'TOTAL' "
					+ "AND estado = 'APROBADO'", java.sql.Timestamp.class, placa(i % VEHICULOS));
		}
		double msNueva = TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - t1) / 1000.0 / repeticiones;

		return """

				Consulta por aviso sobre los mismos datos:
				- reclamaciones-legacy 4.2.0 (`SELECT indemnizacion ... WHERE poliza_id=? AND estado='APROBADO'`): %,d filas transferidas, %d ms.
				- Este servicio (`SELECT MIN(ocurrencia) ... WHERE placa=? AND tipo_perdida='TOTAL' AND estado='APROBADO'`): 1 fila, %.2f ms en promedio (%d consultas).
				""".formatted(filas[0], msLegacy, msNueva, repeticiones);
	}

	private String condiciones(long segundosDatos) {
		var rt = Runtime.getRuntime();
		return """
				Fecha: %s · Equipo: %d núcleos lógicos, heap máx. %d MB · Java %s
				Datos: póliza de flota con %,d vehículos y %,d reclamaciones aprobadas (carga de datos: %d s).
				Base de datos H2 en memoria (modo PostgreSQL), pool de 20 conexiones, una sola instancia.
				Cliente y servidor en la misma JVM y el mismo equipo (HTTP real por localhost).
				Simulador de la PTA: latencia 300-1200 ms, 1 %% de respuestas de 11 s, 5 %% de 503; procesador de órdenes encendido.
				Mezcla: 70 %% daños parciales, 10 %% daños con pérdida total, 10 %% hurto, 3 %% reenvíos con el mismo Idempotency-Key.
				Modelo abierto: tasa fija; el cliente corta a los 6 s como los canales. 20 s de calentamiento no medidos.
				""".formatted(LocalDateTime.now().withNano(0), rt.availableProcessors(), rt.maxMemory() / 1_048_576,
				ManagementFactory.getRuntimeMXBean().getVmVersion(), VEHICULOS, HISTORICO, segundosDatos);
	}

	private static String fila(Fase fase, List<Muestra> m) {
		long ok = m.stream().filter(x -> x.status() == 201).count();
		long cortes = m.stream().filter(x -> x.status() == -1).count();
		return "| %s | %d | %d | %d | %d | %d | %d | %d | %d |%n".formatted(fase.nombre(), m.size(), percentil(m, 50),
				percentil(m, 95), percentil(m, 99), m.stream().mapToLong(Muestra::latenciaMs).max().orElse(0), ok,
				m.size() - ok - cortes, cortes);
	}

	static long percentil(List<Muestra> muestras, int p) {
		long[] ordenadas = muestras.stream().mapToLong(Muestra::latenciaMs).sorted().toArray();
		if (ordenadas.length == 0) {
			return 0;
		}
		int indice = (int) Math.ceil(p / 100.0 * ordenadas.length) - 1;
		return ordenadas[Math.max(0, Math.min(indice, ordenadas.length - 1))];
	}
}
