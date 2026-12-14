package co.rodamar.reclamaciones.pta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import co.rodamar.reclamaciones.dominio.Amparo;
import co.rodamar.reclamaciones.dominio.EstadoOrden;
import co.rodamar.reclamaciones.pta.PtaContrato.Taller;
import co.rodamar.reclamaciones.reclamacion.Reclamacion;
import co.rodamar.reclamaciones.reclamacion.ReclamacionRepository;
import co.rodamar.reclamaciones.reclamacion.ReclamacionService;
import co.rodamar.reclamaciones.reclamacion.SolicitudReclamacion;
import co.rodamar.reclamaciones.soporte.RelojAjustable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Resiliencia del envío de órdenes a la PTA con un doble en memoria: reintentos, órdenes inciertas
 * sin duplicar, falta de cupo, mantenimiento, límite y bloqueo de líder.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:procesador;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class ProcesadorOrdenesTest {

	static final Instant VIERNES = Instant.parse("2026-11-13T15:00:00Z");

	@TestConfiguration
	static class Dobles {
		@Bean
		@Primary
		RelojAjustable relojAjustable() {
			return new RelojAjustable(VIERNES, ZoneId.of("America/Bogota"));
		}

		@Bean
		@Primary
		PtaFalsa ptaFalsa() {
			return new PtaFalsa();
		}
	}

	@Autowired
	ProcesadorOrdenes procesador;
	@Autowired
	ReclamacionService servicio;
	@Autowired
	ReclamacionRepository reclamaciones;
	@Autowired
	PtaFalsa pta;
	@Autowired
	RelojAjustable reloj;
	@Autowired
	CacheTalleres cache;
	@Autowired
	BloqueoLider bloqueo;
	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void preparar() {
		reloj.fijar(VIERNES);
		pta.reiniciar();
		cache.limpiar();
		pta.talleres.put("BOGOTA|HYUNDAI", List.of(new Taller("T-BOG-019", "Calle 80", 5),
				new Taller("T-BOG-012", "Norte", 3), new Taller("T-BOG-044", "Occidente", 0)));
	}

	@AfterEach
	void limpiar() {
		jdbc.update("DELETE FROM reclamacion WHERE idempotency_key IS NOT NULL");
		bloqueo.liberar(ProcesadorOrdenes.BLOQUEO);
	}

	Reclamacion radicarParcial(String placa) {
		var solicitud = new SolicitudReclamacion(placa, Amparo.DANOS, "2026-11-12T15:33:00", "Bogotá", 3_100_000L,
				"granizo", "3204417756", new SolicitudReclamacion.Conductor("CC", "79884123", "Wilson Caicedo"));
		Reclamacion r = servicio.registrar(UUID.randomUUID(), solicitud).reclamacion();
		assertThat(r.getEstadoOrden()).isEqualTo(EstadoOrden.PENDIENTE);
		return r;
	}

	Reclamacion recargar(Reclamacion r) {
		return reclamaciones.findById(r.getId()).orElseThrow();
	}

	@Test
	void creaLaOrdenEnElTallerConMasCupoConLosDatosDelContrato() {
		Reclamacion r = radicarParcial("TGY051");

		assertThat(procesador.procesarLote()).isEqualTo(1);

		Reclamacion actual = recargar(r);
		assertThat(actual.getEstadoOrden()).isEqualTo(EstadoOrden.CREADA);
		assertThat(actual.getOrdenId()).isEqualTo("OT-1");
		assertThat(actual.getCodigoTaller()).isEqualTo("T-BOG-019");
		assertThat(pta.enviadas).singleElement().satisfies(s -> {
			assertThat(s.codigoAseguradora()).isEqualTo("RDM01");
			assertThat(s.numeroReclamacion()).isEqualTo(r.getNumeroReclamacion()).matches("^RDM\\d{9}$");
			assertThat(s.marca()).isEqualTo("HYUNDAI");
			assertThat(s.valorAutorizado()).isEqualTo(3_100_000L);
			assertThat(s.deducibleCliente()).isEqualTo(1_000_000L);
			assertThat(s.celularContacto()).isEqualTo("3204417756");
		});
		// Primer intento: no consulta antes de crear (ahorra una llamada del límite de 2/s).
		assertThat(pta.consultasOrdenes).isZero();
	}

	@Nested
	class SinDuplicar {

		@Test
		void un503DespuesDeCrearNoDuplicaLaOrden() {
			// Regresión HZN634: la PTA creó la orden pero respondió 503.
			pta.guion.add(s -> {
				pta.crear(s);
				return new ResultadoOrden.Incierta("HTTP_503");
			});
			Reclamacion r = radicarParcial("TGY051");

			procesador.procesarLote();
			Reclamacion tras503 = recargar(r);
			assertThat(tras503.getEstadoOrden()).isEqualTo(EstadoOrden.PENDIENTE);
			assertThat(tras503.getOrdenIntentos()).isEqualTo(1);
			assertThat(tras503.isOrdenVerificarPta()).isTrue();
			assertThat(tras503.getOrdenProximoIntento()).isEqualTo(LocalDateTime.of(2026, 11, 13, 10, 0, 30));

			// Antes del próximo intento no se toca.
			assertThat(procesador.procesarLote()).isZero();

			reloj.adelantar(Duration.ofSeconds(31));
			procesador.procesarLote();

			Reclamacion actual = recargar(r);
			assertThat(actual.getEstadoOrden()).isEqualTo(EstadoOrden.CREADA);
			assertThat(actual.getOrdenId()).isEqualTo("OT-1");
			assertThat(pta.ordenes).hasSize(1);
			assertThat(pta.enviadas).hasSize(1);
		}

		@Test
		void siLaInstanciaSeCaeTrasEnviarElSiguienteIntentoConsultaPrimero() {
			// La instancia murió después del POST y antes de guardar el resultado.
			pta.guion.add(s -> {
				pta.crear(s);
				throw new IllegalStateException("reinicio de la instancia");
			});
			Reclamacion r = radicarParcial("TGY051");

			assertThatThrownBy(() -> procesador.procesarLote()).isInstanceOf(IllegalStateException.class);
			assertThat(recargar(r).isOrdenVerificarPta()).isTrue();

			procesador.procesarLote();

			assertThat(recargar(r).getEstadoOrden()).isEqualTo(EstadoOrden.CREADA);
			assertThat(pta.ordenes).hasSize(1);
		}

		@Test
		void un409DeUnaOrdenPropiaLaAdopta() {
			pta.guion.add(s -> {
				pta.crear(s);
				return new ResultadoOrden.PlacaConOrdenAbierta("OT-1");
			});
			Reclamacion r = radicarParcial("TGY051");

			procesador.procesarLote();

			assertThat(recargar(r).getOrdenId()).isEqualTo("OT-1");
			assertThat(pta.enviadas).hasSize(1);
		}

		@Test
		void un409DeOtraReclamacionPruebaElSiguienteTaller() {
			pta.guion.add(s -> new ResultadoOrden.PlacaConOrdenAbierta("OT-ajena"));
			Reclamacion r = radicarParcial("TGY051");

			procesador.procesarLote();

			Reclamacion actual = recargar(r);
			assertThat(actual.getEstadoOrden()).isEqualTo(EstadoOrden.CREADA);
			assertThat(actual.getCodigoTaller()).isEqualTo("T-BOG-012");
		}
	}

	@Nested
	class Cupo {

		@Test
		void tallerSinCupoPasaAlSiguiente() {
			pta.guion.add(s -> new ResultadoOrden.Rechazada(PtaContrato.TALLER_SIN_CUPO));
			Reclamacion r = radicarParcial("TGY051");

			procesador.procesarLote();

			assertThat(recargar(r).getCodigoTaller()).isEqualTo("T-BOG-012");
			assertThat(pta.enviadas).extracting(s -> s.codigoTaller()).containsExactly("T-BOG-019", "T-BOG-012");
		}

		@Test
		void ningunTallerConCupoVaARevisionManual() {
			pta.guion.add(s -> new ResultadoOrden.Rechazada(PtaContrato.TALLER_SIN_CUPO));
			pta.guion.add(s -> new ResultadoOrden.Rechazada(PtaContrato.TALLER_SIN_CUPO));
			Reclamacion r = radicarParcial("TGY051");

			procesador.procesarLote();

			Reclamacion actual = recargar(r);
			assertThat(actual.getEstadoOrden()).isEqualTo(EstadoOrden.REVISION_MANUAL);
			assertThat(actual.getOrdenUltimoError()).isEqualTo("SIN_TALLER_CON_CUPO");
			// T-BOG-044 tiene cupo 0: ni siquiera se intenta.
			assertThat(pta.enviadas).hasSize(2);
		}

		@Test
		void sinTalleresParaLaMarcaVaARevisionManual() {
			pta.talleres.clear();
			Reclamacion r = radicarParcial("TGY051");

			procesador.procesarLote();

			assertThat(recargar(r).getEstadoOrden()).isEqualTo(EstadoOrden.REVISION_MANUAL);
		}

		@Test
		void valorInvalidoVaARevisionManualSinReintentar() {
			pta.guion.add(s -> new ResultadoOrden.Rechazada(PtaContrato.VALOR_INVALIDO));
			Reclamacion r = radicarParcial("TGY051");

			procesador.procesarLote();

			assertThat(recargar(r).getEstadoOrden()).isEqualTo(EstadoOrden.REVISION_MANUAL);
			assertThat(pta.enviadas).hasSize(1);
		}

		@Test
		void laListaDeTalleresSeReutilizaEntreOrdenes() {
			radicarParcial("TGY051");
			radicarParcial("TGW118");

			procesador.procesarLote();

			assertThat(pta.consultasTalleres).isEqualTo(1);
		}
	}

	@Nested
	class FallasDeLaPta {

		@Test
		void mantenimientoReprogramaSinGastarIntentosYPausaElLote() {
			pta.guion.add(s -> new ResultadoOrden.NoProcesada(FallaPta.MANTENIMIENTO));
			Reclamacion r1 = radicarParcial("TGY051");
			Reclamacion r2 = radicarParcial("TGW118");

			assertThat(procesador.procesarLote()).isEqualTo(1);

			Reclamacion actual = recargar(r1);
			assertThat(actual.getEstadoOrden()).isEqualTo(EstadoOrden.PENDIENTE);
			assertThat(actual.getOrdenIntentos()).isZero();
			assertThat(actual.getOrdenUltimoError()).isEqualTo("MANTENIMIENTO");
			assertThat(recargar(r2).getOrdenIntentos()).isZero();
			assertThat(pta.enviadas).hasSize(1);
		}

		@Test
		void elFinDelMantenimientoEsElDomingoALas4() {
			assertThat(procesador.finMantenimiento(LocalDateTime.of(2026, 11, 15, 1, 30)))
					.isEqualTo(LocalDateTime.of(2026, 11, 15, 4, 0));
		}

		@Test
		void limiteExcedidoNoGastaIntentos() {
			pta.guion.add(s -> new ResultadoOrden.NoProcesada(FallaPta.LIMITE_EXCEDIDO));
			Reclamacion r = radicarParcial("TGY051");

			procesador.procesarLote();

			assertThat(recargar(r).getOrdenIntentos()).isZero();
			assertThat(recargar(r).getOrdenUltimoError()).isEqualTo("LIMITE_EXCEDIDO");
		}

		@Test
		void ptaCaidaEnLaConsultaDeTalleresReprogramaConEsperaExponencial() {
			pta.fallaTalleres = new PtaException(FallaPta.NO_DISPONIBLE, "503");
			Reclamacion r = radicarParcial("TGY051");

			procesador.procesarLote();
			assertThat(recargar(r).getOrdenProximoIntento()).isEqualTo(LocalDateTime.of(2026, 11, 13, 10, 0, 30));

			reloj.adelantar(Duration.ofSeconds(31));
			procesador.procesarLote();
			// segundo intento: 30 s × 2^1 = 60 s
			assertThat(recargar(r).getOrdenProximoIntento()).isEqualTo(LocalDateTime.of(2026, 11, 13, 10, 1, 31));
			assertThat(recargar(r).getOrdenIntentos()).isEqualTo(2);
		}

		@Test
		void trasAgotarLosReintentosVaARevisionManual() {
			for (int i = 0; i < 8; i++) {
				pta.guion.add(s -> new ResultadoOrden.Incierta("SocketTimeoutException"));
			}
			Reclamacion r = radicarParcial("TGY051");

			for (int i = 0; i < 8; i++) {
				procesador.procesarLote();
				reloj.adelantar(Duration.ofHours(1));
			}

			Reclamacion actual = recargar(r);
			assertThat(actual.getEstadoOrden()).isEqualTo(EstadoOrden.REVISION_MANUAL);
			assertThat(actual.getOrdenUltimoError()).startsWith("REINTENTOS_AGOTADOS");
		}

		@Test
		void laEsperaTieneTope() {
			assertThat(procesador.espera(0)).isEqualTo(Duration.ofSeconds(30));
			assertThat(procesador.espera(3)).isEqualTo(Duration.ofMinutes(4));
			assertThat(procesador.espera(10)).isEqualTo(Duration.ofMinutes(30));
		}
	}

	@Nested
	class Lider {

		@Test
		void soloUnaInstanciaTieneElBloqueo() {
			BloqueoLider otraInstancia = new BloqueoLider(jdbc, reloj);

			assertThat(bloqueo.adquirir(ProcesadorOrdenes.BLOQUEO, Duration.ofMinutes(2))).isTrue();
			assertThat(otraInstancia.adquirir(ProcesadorOrdenes.BLOQUEO, Duration.ofMinutes(2))).isFalse();
			// La líder renueva sin problema.
			assertThat(bloqueo.adquirir(ProcesadorOrdenes.BLOQUEO, Duration.ofMinutes(2))).isTrue();
		}

		@Test
		void siLaLiderDesapareceOtraTomaElBloqueoAlVencer() {
			BloqueoLider otraInstancia = new BloqueoLider(jdbc, reloj);
			bloqueo.adquirir(ProcesadorOrdenes.BLOQUEO, Duration.ofMinutes(2));

			reloj.adelantar(Duration.ofMinutes(3));

			assertThat(otraInstancia.adquirir(ProcesadorOrdenes.BLOQUEO, Duration.ofMinutes(2))).isTrue();
			otraInstancia.liberar(ProcesadorOrdenes.BLOQUEO);
		}
	}
}
