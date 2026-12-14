package co.rodamar.reclamaciones.pta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestToUriTemplate;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import co.rodamar.reclamaciones.pta.PtaContrato.OrdenSolicitud;
import co.rodamar.reclamaciones.pta.PtaContrato.Taller;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Prueba de contrato del lado consumidor: verifica que cada llamada del cliente a la PTA cumple el
 * contrato de la sección 4.2 (ruta, método, encabezados, nombres y tipos exactos de los campos, sin
 * campos de más) y que cada respuesta del contrato se interpreta como corresponde.
 *
 * <p>Los cuerpos se comparan en modo STRICT: un campo de más (p. ej. datos del conductor) o un
 * nombre distinto hace fallar la prueba.
 */
class PtaContratoTest {

	static final String URL = "http://pta.prueba";
	static final MediaType JSON = MediaType.APPLICATION_JSON;

	static final OrdenSolicitud ORDEN = new OrdenSolicitud("RDM01", "RDM000001000", "TGY051", "HYUNDAI",
			"T-BOG-019", 3_100_000L, 1_000_000L, "3204417756");

	/** Cuerpo exacto que exige el contrato para POST /pta/v1/ordenes. */
	static final String ORDEN_JSON = """
			{"codigoAseguradora":"RDM01","numeroReclamacion":"RDM000001000","placa":"TGY051","marca":"HYUNDAI",
			 "codigoTaller":"T-BOG-019","valorAutorizado":3100000,"deducibleCliente":1000000,
			 "celularContacto":"3204417756"}""";

	MockRestServiceServer pta;
	PtaClienteHttp cliente;

	@BeforeEach
	void configurar() {
		RestClient.Builder builder = RestClient.builder();
		pta = MockRestServiceServer.bindTo(builder).build();
		PtaProperties props = new PtaProperties(URL, "cliente-rdm", "secreto-rdm", "RDM01", Duration.ofSeconds(1),
				Duration.ofSeconds(1), 1000, Duration.ofSeconds(60),
				new PtaProperties.Procesador(false, Duration.ofSeconds(1), 10, 8, Duration.ofSeconds(30),
						Duration.ofMinutes(30), Duration.ofMinutes(2)));
		Clock reloj = Clock.fixed(Instant.parse("2026-11-13T15:00:00Z"), ZoneId.of("America/Bogota"));
		cliente = new PtaClienteHttp(builder, props, new LimitadorTasa(1000), reloj);
	}

	@AfterEach
	void verificar() {
		pta.verify();
	}

	void esperaToken(String token) {
		pta.expect(once(), requestTo(URL + "/pta/v1/token"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(content().contentTypeCompatibleWith(JSON))
				.andExpect(content().json("""
						{"clientId":"cliente-rdm","clientSecret":"secreto-rdm"}""", JsonCompareMode.STRICT))
				.andRespond(withSuccess("""
						{"accessToken":"%s","expiraEn":900}""".formatted(token), JSON));
	}

	@Test
	void crearOrdenPideTokenYEnviaElCuerpoExactoDelContrato() {
		esperaToken("tk-1");
		pta.expect(once(), requestTo(URL + "/pta/v1/ordenes"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("Authorization", "Bearer tk-1"))
				.andExpect(content().contentTypeCompatibleWith(JSON))
				.andExpect(content().json(ORDEN_JSON, JsonCompareMode.STRICT))
				.andExpect(jsonPath("$.numeroReclamacion", matchesPattern("^RDM\\d{9}$")))
				.andExpect(jsonPath("$.celularContacto", matchesPattern("^\\d{10}$")))
				.andRespond(withStatus(HttpStatus.CREATED).contentType(JSON).body("""
						{"ordenId":"OT-2291877","fechaIngresoSugerida":"2026-11-16"}"""));

		assertThat(cliente.crearOrden(ORDEN)).isEqualTo(new ResultadoOrden.Creada("OT-2291877"));
	}

	@Test
	void consultasUsanQueryParamsDelContratoYReutilizanElToken() {
		esperaToken("tk-1");
		pta.expect(requestToUriTemplate(URL + "/pta/v1/talleres?ciudad={c}&marca={m}", "BOGOTA", "HYUNDAI"))
				.andExpect(method(HttpMethod.GET))
				.andExpect(queryParam("ciudad", "BOGOTA"))
				.andExpect(queryParam("marca", "HYUNDAI"))
				.andExpect(header("Authorization", "Bearer tk-1"))
				.andRespond(withSuccess("""
						[{"codigoTaller":"T-BOG-019","nombre":"Calle 80","cupoDisponible":5},
						 {"codigoTaller":"T-BOG-012","nombre":"Norte","cupoDisponible":3}]""", JSON));
		pta.expect(requestToUriTemplate(URL + "/pta/v1/ordenes?numeroReclamacion={n}", "RDM000001000"))
				.andExpect(method(HttpMethod.GET))
				.andExpect(header("Authorization", "Bearer tk-1"))
				.andRespond(withSuccess("""
						[{"ordenId":"OT-1","numeroReclamacion":"RDM000001000","placa":"TGY051","codigoTaller":"T-BOG-019"}]""", JSON));

		assertThat(cliente.talleres("BOGOTA", "HYUNDAI"))
				.containsExactly(new Taller("T-BOG-019", "Calle 80", 5), new Taller("T-BOG-012", "Norte", 3));
		assertThat(cliente.ordenesPorNumero("RDM000001000")).singleElement()
				.satisfies(o -> assertThat(o.codigoTaller()).isEqualTo("T-BOG-019"));
	}

	@Test
	void tokenVencido401SeRenuevaUnaVez() {
		esperaToken("tk-1");
		pta.expect(requestTo(URL + "/pta/v1/ordenes")).andExpect(header("Authorization", "Bearer tk-1"))
				.andRespond(withStatus(HttpStatus.UNAUTHORIZED));
		esperaToken("tk-2");
		pta.expect(requestTo(URL + "/pta/v1/ordenes")).andExpect(header("Authorization", "Bearer tk-2"))
				.andExpect(content().json(ORDEN_JSON, JsonCompareMode.STRICT))
				.andRespond(withStatus(HttpStatus.CREATED).contentType(JSON).body("{\"ordenId\":\"OT-9\"}"));

		assertThat(cliente.crearOrden(ORDEN)).isEqualTo(new ResultadoOrden.Creada("OT-9"));
	}

	ResultadoOrden respuestaOrden(HttpStatus status, String cuerpo) {
		esperaToken("tk-1");
		pta.expect(requestTo(URL + "/pta/v1/ordenes"))
				.andRespond(withStatus(status).contentType(JSON).body(cuerpo));
		return cliente.crearOrden(ORDEN);
	}

	@Test
	void conflicto409DevuelveLaOrdenExistente() {
		assertThat(respuestaOrden(HttpStatus.CONFLICT, """
				{"codigo":"PLACA_CON_ORDEN_ABIERTA","ordenId":"OT-2290431"}"""))
				.isEqualTo(new ResultadoOrden.PlacaConOrdenAbierta("OT-2290431"));
	}

	@Test
	void error422ConservaElCodigoDelContrato() {
		assertThat(respuestaOrden(HttpStatus.UNPROCESSABLE_CONTENT, "{\"codigo\":\"TALLER_SIN_CUPO\"}"))
				.isEqualTo(new ResultadoOrden.Rechazada("TALLER_SIN_CUPO"));
	}

	@Test
	void limite429NoSeConsideraIncierto() {
		assertThat(respuestaOrden(HttpStatus.TOO_MANY_REQUESTS, "{\"codigo\":\"LIMITE_EXCEDIDO\"}"))
				.isEqualTo(new ResultadoOrden.NoProcesada(FallaPta.LIMITE_EXCEDIDO));
	}

	@Test
	void mantenimiento503NoSeConsideraIncierto() {
		assertThat(respuestaOrden(HttpStatus.SERVICE_UNAVAILABLE, "{\"codigo\":\"MANTENIMIENTO\"}"))
				.isEqualTo(new ResultadoOrden.NoProcesada(FallaPta.MANTENIMIENTO));
	}

	@Test
	void otro503EsInciertoPorqueLaOrdenPudoQuedarCreada() {
		assertThat(respuestaOrden(HttpStatus.SERVICE_UNAVAILABLE, "{}"))
				.isInstanceOf(ResultadoOrden.Incierta.class);
	}

	@Test
	void corteDeTiempoEsIncierto() {
		esperaToken("tk-1");
		pta.expect(requestTo(URL + "/pta/v1/ordenes")).andRespond(withException(new SocketTimeoutException("read timed out")));
		assertThat(cliente.crearOrden(ORDEN)).isInstanceOf(ResultadoOrden.Incierta.class);
	}

	@Test
	void consultaEnMantenimientoLanzaFallaDeMantenimiento() {
		esperaToken("tk-1");
		pta.expect(requestToUriTemplate(URL + "/pta/v1/talleres?ciudad={c}&marca={m}", "BOGOTA", "KIA"))
				.andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).contentType(JSON).body("{\"codigo\":\"MANTENIMIENTO\"}"));
		assertThatThrownBy(() -> cliente.talleres("BOGOTA", "KIA"))
				.isInstanceOfSatisfying(PtaException.class, e -> assertThat(e.getFalla()).isEqualTo(FallaPta.MANTENIMIENTO));
	}
}
