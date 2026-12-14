package co.rodamar.reclamaciones.pta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import co.rodamar.reclamaciones.dominio.EstadoOrden;
import co.rodamar.reclamaciones.ptasimulador.SimuladorPta;
import co.rodamar.reclamaciones.reclamacion.ReclamacionRepository;
import co.rodamar.reclamaciones.soporte.RelojAjustable;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;

/**
 * Extremo a extremo por HTTP real: radicación → procesador → cliente HTTP → simulador de la PTA.
 * Comprueba que el servicio y el simulador cumplen el mismo contrato y que las fallas del incidente
 * (503 tras crear, corte por tiempo) no duplican órdenes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
		properties = "spring.datasource.url=jdbc:h2:mem:simulador;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles({ "test", "simulador" })
@ExtendWith(OutputCaptureExtension.class)
class IntegracionSimuladorPtaTest {

	static final Instant VIERNES = Instant.parse("2026-11-13T15:00:00Z");

	@TestConfiguration
	static class Reloj {
		@Bean
		@Primary
		RelojAjustable relojAjustable() {
			return new RelojAjustable(VIERNES, ZoneId.of("America/Bogota"));
		}
	}

	@Autowired
	MockMvc mvc;
	@Autowired
	ProcesadorOrdenes procesador;
	@Autowired
	SimuladorPta simulador;
	@Autowired
	RelojAjustable reloj;
	@Autowired
	CacheTalleres cache;
	@Autowired
	ReclamacionRepository reclamaciones;
	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void preparar() throws InterruptedException {
		reloj.fijar(VIERNES);
		simulador.reiniciar();
		cache.limpiar();
		Thread.sleep(1000); // ventana de límite de tasa del simulador limpia
	}

	@AfterEach
	void limpiar() {
		jdbc.update("DELETE FROM reclamacion WHERE idempotency_key IS NOT NULL");
	}

	String radicar(String placa) throws Exception {
		String cuerpo = """
				{"placa":"%s","amparo":"DANOS","ocurrencia":"2026-11-12T15:33:00-05:00","ciudad":"Bogotá",
				 "valorReparacion":3100000,"descripcion":"granizo en capó","celularContacto":"3204417756",
				 "conductor":{"tipoDocumento":"CC","documento":"79884123","nombre":"Wilson Caicedo Prieto"}}"""
				.formatted(placa);
		String respuesta = mvc.perform(post("/reclamaciones").header("Authorization", "Bearer token-prueba-app")
				.header("Idempotency-Key", UUID.randomUUID().toString())
				.contentType(MediaType.APPLICATION_JSON).content(cuerpo))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.estadoOrden").value("PENDIENTE"))
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(respuesta, "$.id");
	}

	@Test
	void ordenCreadaDeExtremoAExtremoSinDatosPersonalesEnLosLogs(CapturedOutput salida) throws Exception {
		String id = radicar("TGY051");

		procesador.procesarLote();

		mvc.perform(get("/reclamaciones/{id}", id).header("Authorization", "Bearer token-prueba-app"))
				.andExpect(jsonPath("$.estadoOrden").value("CREADA"))
				.andExpect(jsonPath("$.codigoTaller").value("T-BOG-019"))
				.andExpect(jsonPath("$.ordenId").isNotEmpty());
		assertThat(simulador.cupo("T-BOG-019")).isEqualTo(4);
		assertThat(simulador.ordenes()).singleElement().satisfies(o -> {
			assertThat(o.placa()).isEqualTo("TGY051");
			assertThat(o.numeroReclamacion()).matches("^RDM\\d{9}$");
		});

		assertThat(salida.getAll()).contains("orden creada").doesNotContain("3204417756", "79884123", "Wilson");
	}

	@Test
	void un503TrasCrearNoDuplicaLaOrden() throws Exception {
		simulador.forzarErrores(1, true);
		String id = radicar("TGY051");

		procesador.procesarLote();
		assertThat(reclamaciones.findById(id).orElseThrow().getEstadoOrden()).isEqualTo(EstadoOrden.PENDIENTE);
		assertThat(simulador.ordenes()).hasSize(1);

		reloj.adelantar(Duration.ofMinutes(1));
		procesador.procesarLote();

		var r = reclamaciones.findById(id).orElseThrow();
		assertThat(r.getEstadoOrden()).isEqualTo(EstadoOrden.CREADA);
		assertThat(r.getOrdenId()).isEqualTo(simulador.ordenes().getFirst().ordenId());
		assertThat(simulador.ordenes()).hasSize(1);
	}

	@Test
	void unCortePorTiempoNoDuplicaLaOrden() throws Exception {
		String id = radicar("TGY051");
		// Token y talleres sin latencia (quedan en caché); luego la PTA tarda 3 s en el POST, más que el
		// timeout de lectura del cliente en pruebas (2 s), y crea la orden después del corte (regresión TGW880).
		cache.obtener("BOGOTA", "HYUNDAI");
		simulador.forzarLatencia(Duration.ofMillis(3000));
		procesador.procesarLote();
		simulador.forzarLatencia(null);
		Thread.sleep(1500);

		assertThat(reclamaciones.findById(id).orElseThrow().getEstadoOrden()).isEqualTo(EstadoOrden.PENDIENTE);
		assertThat(simulador.ordenes()).hasSize(1);

		reloj.adelantar(Duration.ofMinutes(1));
		procesador.procesarLote();

		assertThat(reclamaciones.findById(id).orElseThrow().getEstadoOrden()).isEqualTo(EstadoOrden.CREADA);
		assertThat(simulador.ordenes()).hasSize(1);
	}

	@Test
	void enMantenimientoLaOrdenEsperaSinGastarIntentos() throws Exception {
		simulador.forzarMantenimiento(true);
		String id = radicar("TGY051");

		procesador.procesarLote();

		var r = reclamaciones.findById(id).orElseThrow();
		assertThat(r.getEstadoOrden()).isEqualTo(EstadoOrden.PENDIENTE);
		assertThat(r.getOrdenIntentos()).isZero();
		assertThat(r.getOrdenUltimoError()).isEqualTo("MANTENIMIENTO");
		assertThat(simulador.ordenes()).isEmpty();
	}

	@Test
	void elSimuladorAplicaElLimiteDeDosSolicitudesPorSegundo() {
		RestClient directo = RestClient.create("http://localhost:18089");
		List<Integer> codigos = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			codigos.add(directo.post().uri("/pta/v1/token").contentType(MediaType.APPLICATION_JSON)
					.body("{\"clientId\":\"rodamar-prueba\",\"clientSecret\":\"secreto-prueba\"}")
					.exchange((req, res) -> res.getStatusCode().value()));
		}
		assertThat(codigos).contains(429);
	}

	@Test
	void elSimuladorExigeElTokenDeLaPta() {
		int codigo = RestClient.create("http://localhost:18089").get().uri("/pta/v1/talleres?ciudad=BOGOTA&marca=KIA")
				.exchange((req, res) -> res.getStatusCode().value());
		assertThat(codigo).isEqualTo(401);
	}
}
