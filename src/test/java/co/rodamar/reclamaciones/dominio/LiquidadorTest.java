package co.rodamar.reclamaciones.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Pruebas unitarias de las reglas de liquidación (sección 4.3), sin Spring ni base de datos.
 * Los casos R-0001..R-0009 son las filas semilla de la sección 4.1.
 */
class LiquidadorTest {

	private final Liquidador liquidador = new Liquidador();

	// Pólizas de la sección 4.1
	private static final Poliza POL_A_1201 = new Poliza(Plan.TOTAL, "2026-02-01", "2027-01-31");
	private static final Poliza POL_A_1202 = new Poliza(Plan.TOTAL, "2025-11-15", "2026-11-14");
	private static final Poliza POL_A_1203 = new Poliza(Plan.PERDIDAS_TOTALES, "2026-06-01", "2027-05-31");
	private static final Poliza POL_F_7001 = new Poliza(Plan.TOTAL, "2026-01-01", "2026-12-31");

	// Vehículos de la sección 4.1: valor asegurado, valor comercial
	private static final Vehiculo JRT482 = new Vehiculo(POL_A_1201, 88_000_000, 81_500_000);
	private static final Vehiculo KLM705 = new Vehiculo(POL_A_1202, 62_000_000, 54_300_000);
	private static final Vehiculo GHT219 = new Vehiculo(POL_A_1203, 70_000_000, 66_900_000);
	private static final Vehiculo TGW118 = new Vehiculo(POL_F_7001, 52_000_000, 49_800_000);
	private static final Vehiculo TGW342 = new Vehiculo(POL_F_7001, 46_000_000, 49_800_000);
	private static final Vehiculo TGX907 = new Vehiculo(POL_F_7001, 52_000_000, 47_200_000);

	private static final LocalDateTime PERDIDA_TOTAL_KLM705 = LocalDateTime.parse("2026-10-30T23:50");

	record Poliza(Plan plan, String inicio, String fin) {
	}

	record Vehiculo(Poliza poliza, long valorAsegurado, long valorComercial) {
	}

	private static DatosLiquidacion datos(Vehiculo v, Amparo amparo, String ocurrencia, String aviso,
			Long valorReparacion, LocalDateTime perdidaTotalPrevia) {
		return new DatosLiquidacion(v.poliza().plan(), LocalDate.parse(v.poliza().inicio()),
				LocalDate.parse(v.poliza().fin()), v.valorAsegurado(), v.valorComercial(), amparo,
				LocalDateTime.parse(ocurrencia), LocalDate.parse(aviso), valorReparacion,
				Optional.ofNullable(perdidaTotalPrevia));
	}

	static Stream<Arguments> filasSemilla() {
		return Stream.of(
				Arguments.of("R-0001", datos(JRT482, Amparo.DANOS, "2026-03-14T18:10", "2026-03-15", 6_400_000L, null),
						new Liquidacion(EstadoReclamacion.APROBADO, null, TipoPerdida.PARCIAL, 1_000_000L, 5_400_000L, false, EstadoOrden.PENDIENTE)),
				Arguments.of("R-0002", datos(JRT482, Amparo.DANOS, "2026-08-22T07:45", "2026-08-29", 12_800_000L, null),
						new Liquidacion(EstadoReclamacion.APROBADO, null, TipoPerdida.PARCIAL, 1_280_000L, 11_520_000L, true, EstadoOrden.PENDIENTE)),
				Arguments.of("R-0003", datos(KLM705, Amparo.DANOS, "2026-10-30T23:50", "2026-11-01", 44_000_000L, null),
						new Liquidacion(EstadoReclamacion.APROBADO, null, TipoPerdida.TOTAL, 5_430_000L, 48_870_000L, false, EstadoOrden.NO_APLICA)),
				Arguments.of("R-0004", datos(KLM705, Amparo.DANOS, "2026-11-10T12:00", "2026-11-10", 3_000_000L, PERDIDA_TOTAL_KLM705),
						new Liquidacion(EstadoReclamacion.RECHAZADO, MotivoRechazo.VEHICULO_CON_PERDIDA_TOTAL, null, null, 0L, false, EstadoOrden.NO_APLICA)),
				Arguments.of("R-0005", datos(GHT219, Amparo.DANOS, "2026-07-05T16:30", "2026-07-06", 9_500_000L, null),
						new Liquidacion(EstadoReclamacion.RECHAZADO, MotivoRechazo.PERDIDA_PARCIAL_NO_CUBIERTA, TipoPerdida.PARCIAL, null, 0L, false, EstadoOrden.NO_APLICA)),
				Arguments.of("R-0006", datos(GHT219, Amparo.HURTO, "2026-05-28T21:00", "2026-06-02", null, null),
						new Liquidacion(EstadoReclamacion.RECHAZADO, MotivoRechazo.POLIZA_NO_VIGENTE, null, null, 0L, true, EstadoOrden.NO_APLICA)),
				Arguments.of("R-0007", datos(TGW118, Amparo.DANOS, "2026-09-03T09:20", "2026-09-03", 4_200_000L, null),
						new Liquidacion(EstadoReclamacion.APROBADO, null, TipoPerdida.PARCIAL, 1_000_000L, 3_200_000L, false, EstadoOrden.PENDIENTE)),
				Arguments.of("R-0008", datos(TGW342, Amparo.HURTO, "2026-10-15T03:10", "2026-10-16", null, null),
						new Liquidacion(EstadoReclamacion.APROBADO, null, TipoPerdida.TOTAL, 4_600_000L, 41_400_000L, false, EstadoOrden.NO_APLICA)),
				Arguments.of("R-0009", datos(TGX907, Amparo.DANOS, "2026-11-12T15:40", "2026-11-12", 2_600_000L, null),
						new Liquidacion(EstadoReclamacion.APROBADO, null, TipoPerdida.PARCIAL, 1_000_000L, 1_600_000L, false, EstadoOrden.PENDIENTE)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("filasSemilla")
	@DisplayName("Reproduce la liquidación de cada fila semilla")
	void reproduceFilasSemilla(String id, DatosLiquidacion datos, Liquidacion esperada) {
		assertThat(liquidador.liquidar(datos)).isEqualTo(esperada);
	}

	@Nested
	@DisplayName("Vigencia")
	class Vigencia {

		@Test
		void ocurrenciaElUltimoDiaDeVigenciaEstaCubiertaAunqueElAvisoLlegueDespues() {
			var r = liquidador.liquidar(datos(KLM705, Amparo.DANOS, "2026-11-14T23:59", "2026-11-16", 3_000_000L, null));
			assertThat(r.estado()).isEqualTo(EstadoReclamacion.APROBADO);
		}

		@Test
		void ocurrenciaElPrimerDiaDeVigenciaEstaCubierta() {
			var r = liquidador.liquidar(datos(GHT219, Amparo.HURTO, "2026-06-01T00:00", "2026-06-01", null, null));
			assertThat(r.estado()).isEqualTo(EstadoReclamacion.APROBADO);
		}

		@Test
		void ocurrenciaPosteriorAlFinDeVigenciaSeRechaza() {
			var r = liquidador.liquidar(datos(KLM705, Amparo.DANOS, "2026-11-15T00:00", "2026-11-15", 3_000_000L, null));
			assertThat(r.motivoRechazo()).isEqualTo(MotivoRechazo.POLIZA_NO_VIGENTE);
			assertThat(r.indemnizacion()).isZero();
			assertThat(r.estadoOrden()).isEqualTo(EstadoOrden.NO_APLICA);
		}
	}

	@Nested
	@DisplayName("Pérdida total previa")
	class PerdidaTotalPrevia {

		@Test
		void ocurrenciaAnteriorALaPerdidaTotalSeLiquidaNormalmente() {
			// Aviso tardío de un hecho ocurrido antes de la pérdida total: el vehículo aún estaba cubierto.
			var r = liquidador.liquidar(datos(KLM705, Amparo.DANOS, "2026-10-20T10:00", "2026-11-02", 3_000_000L, PERDIDA_TOTAL_KLM705));
			assertThat(r.estado()).isEqualTo(EstadoReclamacion.APROBADO);
			assertThat(r.avisoExtemporaneo()).isTrue();
		}

		@Test
		void hurtoPosteriorALaPerdidaTotalSeRechaza() {
			var r = liquidador.liquidar(datos(KLM705, Amparo.HURTO, "2026-10-31T08:00", "2026-10-31", null, PERDIDA_TOTAL_KLM705));
			assertThat(r.motivoRechazo()).isEqualTo(MotivoRechazo.VEHICULO_CON_PERDIDA_TOTAL);
		}
	}

	@Nested
	@DisplayName("Clasificación de la pérdida")
	class Clasificacion {

		@ParameterizedTest(name = "reparación {0} sobre comercial 54.300.000 → {1}")
		@CsvSource({ "40725000, TOTAL", "40724999, PARCIAL", "54300000, TOTAL" })
		void umbralDel75PorCientoEsInclusivo(long reparacion, TipoPerdida esperado) {
			assertThat(Liquidador.clasificar(Amparo.DANOS, reparacion, 54_300_000L)).isEqualTo(esperado);
		}

		@Test
		void umbralSeRedondeaHaciaArribaCuandoNoEsExacto() {
			// 75 % de 81.500.001 = 61.125.000,75 → la primera reparación que es pérdida total es 61.125.001
			assertThat(Liquidador.umbralPerdidaTotal(81_500_001L)).isEqualTo(61_125_001L);
			assertThat(Liquidador.clasificar(Amparo.DANOS, 61_125_001L, 81_500_001L)).isEqualTo(TipoPerdida.TOTAL);
			assertThat(Liquidador.clasificar(Amparo.DANOS, 61_125_000L, 81_500_001L)).isEqualTo(TipoPerdida.PARCIAL);
		}

		@Test
		void hurtoSiempreEsPerdidaTotal() {
			assertThat(Liquidador.clasificar(Amparo.HURTO, null, 49_800_000L)).isEqualTo(TipoPerdida.TOTAL);
		}

		@Test
		void perdidaTotalPorDanosEnPlanPerdidasTotalesSeAprueba() {
			var r = liquidador.liquidar(datos(GHT219, Amparo.DANOS, "2026-07-05T16:30", "2026-07-06", 50_175_000L, null));
			// base = min(66.900.000, 70.000.000); deducible 6.690.000
			assertThat(r).isEqualTo(new Liquidacion(EstadoReclamacion.APROBADO, null, TipoPerdida.TOTAL, 6_690_000L,
					60_210_000L, false, EstadoOrden.NO_APLICA));
		}
	}

	@Nested
	@DisplayName("Deducible e indemnización")
	class Deducible {

		@Test
		void reparacionMenorQueElDeducibleMinimoDejaIndemnizacionEnCeroYSinOrden() {
			var r = liquidador.liquidar(datos(TGW118, Amparo.DANOS, "2026-09-03T09:20", "2026-09-03", 800_000L, null));
			assertThat(r.deducibleAplicado()).isEqualTo(800_000L);
			assertThat(r.indemnizacion()).isZero();
			assertThat(r.estado()).isEqualTo(EstadoReclamacion.APROBADO);
			assertThat(r.estadoOrden()).isEqualTo(EstadoOrden.NO_APLICA);
		}

		@Test
		void deducibleParcialSeRedondeaAlPesoMasCercano() {
			var r = liquidador.liquidar(datos(TGW118, Amparo.DANOS, "2026-09-03T09:20", "2026-09-03", 12_345_675L, null));
			assertThat(r.deducibleAplicado()).isEqualTo(1_234_568L);
			assertThat(r.indemnizacion()).isEqualTo(11_111_107L);
		}

		@Test
		void perdidaTotalUsaElMenorEntreComercialYAsegurado() {
			// TGW342: asegurado 46.000.000 < comercial 49.800.000
			var r = liquidador.liquidar(datos(TGW342, Amparo.DANOS, "2026-09-01T10:00", "2026-09-01", 40_000_000L, null));
			assertThat(r.deducibleAplicado()).isEqualTo(4_600_000L);
			assertThat(r.indemnizacion()).isEqualTo(41_400_000L);
		}

		@Test
		void lasPerdidasParcialesAnterioresNoReducenNada() {
			// Regresión del incidente del 12-nov: la liquidación no depende de lo ya indemnizado en la póliza.
			var r = liquidador.liquidar(datos(TGX907, Amparo.DANOS, "2026-11-12T15:40", "2026-11-12", 3_100_000L, null));
			assertThat(r.estado()).isEqualTo(EstadoReclamacion.APROBADO);
			assertThat(r.indemnizacion()).isEqualTo(2_100_000L);
		}
	}

	@Nested
	@DisplayName("Plazo de aviso")
	class PlazoAviso {

		@ParameterizedTest(name = "ocurrencia 2026-09-03, aviso {0} → extemporáneo={1}")
		@CsvSource({ "2026-09-03, false", "2026-09-06, false", "2026-09-07, true" })
		void plazoDeTresDiasCalendario(LocalDate aviso, boolean extemporaneo) {
			assertThat(Liquidador.esExtemporaneo(LocalDate.parse("2026-09-03"), aviso)).isEqualTo(extemporaneo);
		}

		@Test
		void avisoExtemporaneoSeLiquidaIgual() {
			var r = liquidador.liquidar(datos(TGW118, Amparo.DANOS, "2026-09-03T09:20", "2026-09-20", 4_200_000L, null));
			assertThat(r.estado()).isEqualTo(EstadoReclamacion.APROBADO);
			assertThat(r.indemnizacion()).isEqualTo(3_200_000L);
			assertThat(r.avisoExtemporaneo()).isTrue();
		}
	}

	@Test
	void danosSinValorDeReparacionEsUnErrorDeProgramacion() {
		assertThatThrownBy(() -> datos(TGW118, Amparo.DANOS, "2026-09-03T09:20", "2026-09-03", null, null))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
