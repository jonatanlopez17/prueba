package co.rodamar.reclamaciones.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

import co.rodamar.reclamaciones.reclamacion.ReclamacionRepository;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pruebas de los 3 endpoints contra H2 con los datos semilla de la sección 4.1.
 * El reloj está fijo en 2026-11-13 10:00 hora de Colombia. Cada prueba revierte sus cambios.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ReclamacionesApiTest {

	static final String TOKEN = "Bearer token-prueba-app";

	@TestConfiguration
	static class RelojFijo {
		@Bean
		@Primary
		Clock relojPrueba() {
			return Clock.fixed(Instant.parse("2026-11-13T15:00:00Z"), ZoneId.of("America/Bogota"));
		}
	}

	@Autowired
	MockMvc mvc;

	@Autowired
	ReclamacionRepository reclamaciones;

	static String danos(String placa, String ocurrencia, long valorReparacion) {
		return """
				{"placa":"%s","amparo":"DANOS","ocurrencia":"%s","ciudad":"BOGOTA","valorReparacion":%d,
				 "descripcion":"granizo en capó y techo","celularContacto":"3204417756",
				 "conductor":{"tipoDocumento":"CC","documento":"79884123","nombre":"Wilson Caicedo Prieto"}}"""
				.formatted(placa, ocurrencia, valorReparacion);
	}

	static String hurto(String placa, String ocurrencia) {
		return """
				{"placa":"%s","amparo":"HURTO","ocurrencia":"%s","ciudad":"BOGOTA","celularContacto":"3204417756"}"""
				.formatted(placa, ocurrencia);
	}

	ResultActions radicar(String cuerpo) throws Exception {
		return radicar(UUID.randomUUID().toString(), cuerpo);
	}

	ResultActions radicar(String idempotencyKey, String cuerpo) throws Exception {
		return mvc.perform(post("/reclamaciones").header("Authorization", TOKEN)
				.header("Idempotency-Key", idempotencyKey).contentType(MediaType.APPLICATION_JSON).content(cuerpo));
	}

	@Nested
	class Autenticacion {

		@Test
		void sinTokenResponde401() throws Exception {
			mvc.perform(get("/reclamaciones/R-0001")).andExpect(status().isUnauthorized());
		}

		@Test
		void tokenInvalidoResponde401() throws Exception {
			mvc.perform(get("/vehiculos/JRT482/cobertura").header("Authorization", "Bearer otro"))
					.andExpect(status().isUnauthorized());
			mvc.perform(post("/reclamaciones").header("Authorization", "Basic abc")
					.contentType(MediaType.APPLICATION_JSON).content("{}"))
					.andExpect(status().isUnauthorized());
		}

		@Test
		void tokenDeLaLineaDeAsistenciaTambienEsValido() throws Exception {
			mvc.perform(get("/reclamaciones/R-0001").header("Authorization", "Bearer token-prueba-linea"))
					.andExpect(status().isOk());
		}

		@Test
		void healthNoExigeToken() throws Exception {
			mvc.perform(get("/actuator/health")).andExpect(status().isOk());
		}
	}

	@Nested
	class RadicarReclamacion {

		@Test
		void perdidaParcialDeFlotaSeApruebaYQuedaPendienteDeOrden() throws Exception {
			// Caso INC-5520: taxi de POL-F-7001 por granizo; no debe rechazarse por "valor asegurado agotado".
			radicar(danos("TGY051", "2026-11-12T15:33:00-05:00", 3_100_000))
					.andExpect(status().isCreated())
					.andExpect(header().string("Idempotent-Replayed", "false"))
					.andExpect(jsonPath("$.id").isNotEmpty())
					.andExpect(jsonPath("$.numeroReclamacion", matchesPattern("^RDM\\d{9}$")))
					.andExpect(jsonPath("$.estado").value("APROBADO"))
					.andExpect(jsonPath("$.motivoRechazo").value(nullValue()))
					.andExpect(jsonPath("$.tipoPerdida").value("PARCIAL"))
					.andExpect(jsonPath("$.deducibleAplicado").value(1_000_000))
					.andExpect(jsonPath("$.indemnizacion").value(2_100_000))
					.andExpect(jsonPath("$.avisoExtemporaneo").value(false))
					.andExpect(jsonPath("$.estadoOrden").value("PENDIENTE"))
					.andExpect(jsonPath("$.fechaAviso").value("2026-11-13"))
					.andExpect(jsonPath("$.poliza").value("POL-F-7001"))
					.andExpect(content().string(not(containsString("79884123"))))
					.andExpect(content().string(not(containsString("3204417756"))))
					.andExpect(content().string(not(containsString("Wilson"))));
		}

		@Test
		void hurtoAprobadoEsPerdidaTotalSinOrden() throws Exception {
			radicar(hurto("TGY051", "2026-11-12T22:00:00"))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.tipoPerdida").value("TOTAL"))
					.andExpect(jsonPath("$.deducibleAplicado").value(4_980_000))
					.andExpect(jsonPath("$.indemnizacion").value(44_820_000))
					.andExpect(jsonPath("$.estadoOrden").value("NO_APLICA"));
		}

		@Test
		void despuesDeUnaPerdidaTotalLosAvisosPosterioresSeRechazan() throws Exception {
			radicar(hurto("TGY051", "2026-11-10T22:00:00")).andExpect(jsonPath("$.estado").value("APROBADO"));

			radicar(danos("TGY051", "2026-11-12T15:00:00", 2_000_000))
					.andExpect(jsonPath("$.estado").value("RECHAZADO"))
					.andExpect(jsonPath("$.motivoRechazo").value("VEHICULO_CON_PERDIDA_TOTAL"))
					.andExpect(jsonPath("$.indemnizacion").value(0));

			// Los demás vehículos de la póliza siguen cubiertos.
			radicar(danos("TGW118", "2026-11-12T15:00:00", 2_000_000))
					.andExpect(jsonPath("$.estado").value("APROBADO"));
		}

		@Test
		void vehiculoConPerdidaTotalSemillaSeRechaza() throws Exception {
			radicar(danos("KLM705", "2026-11-12T15:00:00", 3_000_000))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.estado").value("RECHAZADO"))
					.andExpect(jsonPath("$.motivoRechazo").value("VEHICULO_CON_PERDIDA_TOTAL"))
					.andExpect(jsonPath("$.tipoPerdida").value(nullValue()))
					.andExpect(jsonPath("$.estadoOrden").value("NO_APLICA"));
		}

		@Test
		void perdidaParcialEnPlanPerdidasTotalesSeRechaza() throws Exception {
			radicar(danos("GHT219", "2026-11-12T08:00:00", 9_500_000))
					.andExpect(jsonPath("$.estado").value("RECHAZADO"))
					.andExpect(jsonPath("$.motivoRechazo").value("PERDIDA_PARCIAL_NO_CUBIERTA"))
					.andExpect(jsonPath("$.tipoPerdida").value("PARCIAL"))
					.andExpect(jsonPath("$.deducibleAplicado").value(nullValue()))
					.andExpect(jsonPath("$.indemnizacion").value(0));
		}

		@Test
		void ocurrenciaFueraDeVigenciaSeRechazaYSeMarcaExtemporanea() throws Exception {
			radicar(hurto("GHT219", "2026-05-28T21:00:00"))
					.andExpect(jsonPath("$.estado").value("RECHAZADO"))
					.andExpect(jsonPath("$.motivoRechazo").value("POLIZA_NO_VIGENTE"))
					.andExpect(jsonPath("$.avisoExtemporaneo").value(true));
		}

		@Test
		void avisoExtemporaneoSeLiquida() throws Exception {
			radicar(danos("JRT482", "2026-11-05T09:00:00", 6_400_000))
					.andExpect(jsonPath("$.estado").value("APROBADO"))
					.andExpect(jsonPath("$.indemnizacion").value(5_400_000))
					.andExpect(jsonPath("$.avisoExtemporaneo").value(true));
		}

		@Test
		void ocurrenciaConDesplazamientoSeConvierteAHoraDeColombia() throws Exception {
			radicar(danos("JRT482", "2026-11-13T02:00:00Z", 6_400_000))
					.andExpect(jsonPath("$.ocurrencia", containsString("2026-11-12T21:00")));
		}

		@Test
		void placaInexistenteResponde404() throws Exception {
			radicar(danos("ZZZ999", "2026-11-12T15:00:00", 3_000_000)).andExpect(status().isNotFound());
		}
	}

	@Nested
	class Idempotencia {

		@Test
		void elReenvioConLaMismaClaveDevuelveLaMismaReclamacionSinDuplicar() throws Exception {
			String clave = UUID.randomUUID().toString();
			String cuerpo = danos("TGW118", "2026-11-12T15:00:00", 3_000_000);
			long antes = reclamaciones.count();

			String id = com.jayway.jsonpath.JsonPath.read(
					radicar(clave, cuerpo).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
					"$.id");

			radicar(clave, cuerpo)
					.andExpect(status().isCreated())
					.andExpect(header().string("Idempotent-Replayed", "true"))
					.andExpect(jsonPath("$.id").value(id));

			org.assertj.core.api.Assertions.assertThat(reclamaciones.count()).isEqualTo(antes + 1);
		}

		@Test
		void laMismaClaveConOtroCuerpoResponde422() throws Exception {
			String clave = UUID.randomUUID().toString();
			radicar(clave, danos("TGW118", "2026-11-12T15:00:00", 3_000_000)).andExpect(status().isCreated());

			radicar(clave, danos("TGW118", "2026-11-12T15:00:00", 9_000_000))
					.andExpect(status().isUnprocessableContent());
		}
	}

	@Nested
	class DatosSensibles {

		@Autowired
		org.springframework.jdbc.core.JdbcTemplate jdbc;

		@Test
		void celularYConductorQuedanCifradosEnLaBaseDeDatos() throws Exception {
			String id = com.jayway.jsonpath.JsonPath.read(radicar(danos("TGW118", "2026-11-12T15:00:00", 3_000_000))
					.andReturn().getResponse().getContentAsString(), "$.id");

			var fila = jdbc.queryForMap(
					"SELECT celular_contacto, conductor_documento, conductor_nombre FROM reclamacion WHERE id = ?", id);
			org.assertj.core.api.Assertions.assertThat(fila.values()).allSatisfy(v -> org.assertj.core.api.Assertions
					.assertThat((String) v).startsWith("v1:").doesNotContain("3204417756", "79884123", "Wilson"));
			// Y se descifran al leer la entidad.
			org.assertj.core.api.Assertions.assertThat(reclamaciones.findById(id).orElseThrow().getCelularContacto())
					.isEqualTo("3204417756");
		}

		@Test
		void elDocumentoDelPropietarioEstaCifradoEnLaBaseDeDatos() {
			org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
					"SELECT documento_propietario FROM vehiculo WHERE placa = 'JRT482'", String.class))
					.startsWith("v1:").doesNotContain("43555120");
		}
	}

	@Nested
	class Validacion {

		@Test
		void sinIdempotencyKeyResponde400() throws Exception {
			mvc.perform(post("/reclamaciones").header("Authorization", TOKEN).contentType(MediaType.APPLICATION_JSON)
					.content(danos("TGW118", "2026-11-12T15:00:00", 3_000_000)))
					.andExpect(status().isBadRequest());
		}

		@Test
		void idempotencyKeyQueNoEsUuidResponde400() throws Exception {
			radicar("no-es-uuid", danos("TGW118", "2026-11-12T15:00:00", 3_000_000))
					.andExpect(status().isBadRequest());
		}

		@Test
		void danosSinValorDeReparacionNiConductorResponde400ConLosCampos() throws Exception {
			radicar("""
					{"placa":"TGW118","amparo":"DANOS","ocurrencia":"2026-11-12T15:00:00","ciudad":"BOGOTA",
					 "celularContacto":"3204417756"}""")
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errores[*].campo", hasItem("valorReparacionCoherente")))
					.andExpect(jsonPath("$.errores[*].campo", hasItem("conductorPresenteEnDanos")));
		}

		@Test
		void hurtoConValorDeReparacionResponde400() throws Exception {
			radicar("""
					{"placa":"TGW118","amparo":"HURTO","ocurrencia":"2026-11-12T15:00:00","ciudad":"BOGOTA",
					 "valorReparacion":1000000,"celularContacto":"3204417756"}""")
					.andExpect(status().isBadRequest());
		}

		@Test
		void celularInvalidoResponde400SinEcoDelValor() throws Exception {
			radicar(danos("TGW118", "2026-11-12T15:00:00", 3_000_000).replace("3204417756", "320441775"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errores[*].campo", hasItem("celularContacto")))
					.andExpect(content().string(not(containsString("320441775"))));
		}

		@Test
		void descripcionDeMasDe500CaracteresResponde400() throws Exception {
			radicar(danos("TGW118", "2026-11-12T15:00:00", 3_000_000)
					.replace("granizo en capó y techo", "x".repeat(501)))
					.andExpect(status().isBadRequest());
		}

		@Test
		void amparoDesconocidoResponde400() throws Exception {
			radicar(hurto("TGW118", "2026-11-12T15:00:00").replace("HURTO", "INCENDIO"))
					.andExpect(status().isBadRequest());
		}

		@Test
		void ocurrenciaFuturaResponde400() throws Exception {
			radicar(danos("TGW118", "2026-11-13T11:00:00", 3_000_000)).andExpect(status().isBadRequest());
		}

		@Test
		void ocurrenciaMalFormadaResponde400() throws Exception {
			radicar(danos("TGW118", "12/11/2026", 3_000_000)).andExpect(status().isBadRequest());
		}
	}

	@Nested
	class ConsultarReclamacion {

		@Test
		void devuelveUnaReclamacionSemilla() throws Exception {
			mvc.perform(get("/reclamaciones/R-0003").header("Authorization", TOKEN))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.numeroReclamacion").value("RDM000000003"))
					.andExpect(jsonPath("$.tipoPerdida").value("TOTAL"))
					.andExpect(jsonPath("$.deducibleAplicado").value(5_430_000))
					.andExpect(jsonPath("$.indemnizacion").value(48_870_000))
					.andExpect(jsonPath("$.estadoOrden").value("NO_APLICA"))
					.andExpect(jsonPath("$.ordenId").value(nullValue()))
					.andExpect(jsonPath("$.codigoTaller").value(nullValue()));
		}

		@Test
		void devuelveUnaReclamacionRecienRadicada() throws Exception {
			String id = com.jayway.jsonpath.JsonPath.read(radicar(danos("TGX907", "2026-11-12T16:00:00", 2_600_000))
					.andReturn().getResponse().getContentAsString(), "$.id");

			mvc.perform(get("/reclamaciones/{id}", id).header("Authorization", TOKEN))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.estadoOrden").value("PENDIENTE"))
					.andExpect(jsonPath("$.indemnizacion").value(1_600_000));
		}

		@Test
		void idInexistenteResponde404() throws Exception {
			mvc.perform(get("/reclamaciones/no-existe").header("Authorization", TOKEN))
					.andExpect(status().isNotFound());
		}
	}

	@Nested
	class Cobertura {

		@Test
		void coberturaVigenteConUmbralDePerdidaTotal() throws Exception {
			mvc.perform(get("/vehiculos/JRT482/cobertura").param("fecha", "2026-11-13").header("Authorization", TOKEN))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.placa").value("JRT482"))
					.andExpect(jsonPath("$.poliza").value("POL-A-1201"))
					.andExpect(jsonPath("$.plan").value("TOTAL"))
					.andExpect(jsonPath("$.vigenciaDesde").value("2026-02-01"))
					.andExpect(jsonPath("$.vigenciaHasta").value("2027-01-31"))
					.andExpect(jsonPath("$.valorAsegurado").value(88_000_000))
					.andExpect(jsonPath("$.valorComercial").value(81_500_000))
					.andExpect(jsonPath("$.umbralPerdidaTotal").value(61_125_000))
					.andExpect(jsonPath("$.coberturaTerminada").value(false))
					.andExpect(content().string(not(containsString("43555120"))));
		}

		@Test
		void coberturaTerminaDesdeLaFechaDeLaPerdidaTotal() throws Exception {
			mvc.perform(get("/vehiculos/KLM705/cobertura").param("fecha", "2026-10-29").header("Authorization", TOKEN))
					.andExpect(jsonPath("$.coberturaTerminada").value(false))
					.andExpect(jsonPath("$.umbralPerdidaTotal").value(40_725_000));
			mvc.perform(get("/vehiculos/KLM705/cobertura").param("fecha", "2026-10-30").header("Authorization", TOKEN))
					.andExpect(jsonPath("$.coberturaTerminada").value(true));
		}

		@Test
		void sinFechaUsaLaFechaActual() throws Exception {
			mvc.perform(get("/vehiculos/TGW342/cobertura").header("Authorization", TOKEN))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.coberturaTerminada").value(true));
		}

		@Test
		void placaInexistenteResponde404() throws Exception {
			mvc.perform(get("/vehiculos/ZZZ999/cobertura").header("Authorization", TOKEN))
					.andExpect(status().isNotFound());
		}

		@Test
		void fechaMalFormadaResponde400() throws Exception {
			mvc.perform(get("/vehiculos/JRT482/cobertura").param("fecha", "13-11-2026").header("Authorization", TOKEN))
					.andExpect(status().isBadRequest());
		}
	}
}
