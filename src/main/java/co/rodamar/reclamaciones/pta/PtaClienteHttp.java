package co.rodamar.reclamaciones.pta;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

import co.rodamar.reclamaciones.pta.PtaContrato.ErrorPta;
import co.rodamar.reclamaciones.pta.PtaContrato.OrdenCreada;
import co.rodamar.reclamaciones.pta.PtaContrato.OrdenPta;
import co.rodamar.reclamaciones.pta.PtaContrato.OrdenSolicitud;
import co.rodamar.reclamaciones.pta.PtaContrato.Taller;
import co.rodamar.reclamaciones.pta.PtaContrato.TokenRespuesta;
import co.rodamar.reclamaciones.pta.PtaContrato.TokenSolicitud;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;

/**
 * Cliente HTTP de la PTA.
 * <ul>
 * <li>Reutiliza el token hasta 60 s antes de que venza y lo renueva una vez si la PTA responde 401.</li>
 * <li>Pasa cada solicitud (incluido el token) por el limitador de tasa.</li>
 * <li>Nunca lanza excepciones por códigos HTTP del contrato: los traduce a {@link ResultadoOrden}
 * o a {@link PtaException} para que el procesador decida.</li>
 * <li>Solo registra número de reclamación, placa, taller, código y duración; nunca el celular.</li>
 * </ul>
 */
public class PtaClienteHttp implements PtaPuerto {

	private static final Logger log = LoggerFactory.getLogger(PtaClienteHttp.class);
	private static final long MARGEN_TOKEN_SEGUNDOS = 60;

	private final RestClient rest;
	private final PtaProperties props;
	private final LimitadorTasa limitador;
	private final Clock reloj;

	private String token;
	private Instant tokenVence = Instant.EPOCH;

	public PtaClienteHttp(RestClient.Builder builder, PtaProperties props, LimitadorTasa limitador, Clock reloj) {
		this.rest = builder.baseUrl(props.url()).build();
		this.props = props;
		this.limitador = limitador;
		this.reloj = reloj;
	}

	@Override
	public List<Taller> talleres(String ciudad, String marca) {
		return conToken("talleres", t -> {
			limitador.adquirir();
			return rest.get()
					.uri(u -> u.path(PtaContrato.RUTA_TALLERES).queryParam("ciudad", ciudad).queryParam("marca", marca).build())
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + t)
					.accept(MediaType.APPLICATION_JSON)
					.exchange((req, res) -> res.getStatusCode().is2xxSuccessful()
							? Respuesta.ok(Arrays.asList(res.bodyTo(Taller[].class)))
							: Respuesta.<List<Taller>>error(res.getStatusCode(), leerError(res)));
		});
	}

	@Override
	public List<OrdenPta> ordenesPorNumero(String numeroReclamacion) {
		return conToken("ordenesPorNumero", t -> {
			limitador.adquirir();
			return rest.get()
					.uri(u -> u.path(PtaContrato.RUTA_ORDENES).queryParam("numeroReclamacion", numeroReclamacion).build())
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + t)
					.accept(MediaType.APPLICATION_JSON)
					.exchange((req, res) -> res.getStatusCode().is2xxSuccessful()
							? Respuesta.ok(Arrays.asList(res.bodyTo(OrdenPta[].class)))
							: Respuesta.<List<OrdenPta>>error(res.getStatusCode(), leerError(res)));
		});
	}

	@Override
	public ResultadoOrden crearOrden(OrdenSolicitud solicitud) {
		long inicio = System.nanoTime();
		ResultadoOrden resultado;
		try {
			resultado = enviarOrden(solicitud, obtenerToken(), true);
		} catch (PtaException e) {
			resultado = new ResultadoOrden.NoProcesada(e.getFalla());
		} catch (ResourceAccessException e) {
			// Corte por tiempo o error de red: la PTA pudo haber creado la orden.
			resultado = new ResultadoOrden.Incierta(e.getCause() != null ? e.getCause().getClass().getSimpleName() : "IO");
		}
		log.info("pta POST ordenes numeroReclamacion={} placa={} taller={} resultado={} dur_ms={}",
				solicitud.numeroReclamacion(), solicitud.placa(), solicitud.codigoTaller(), resultado,
				(System.nanoTime() - inicio) / 1_000_000);
		return resultado;
	}

	private ResultadoOrden enviarOrden(OrdenSolicitud solicitud, String t, boolean reintentarToken) {
		limitador.adquirir();
		Object r = rest.post()
				.uri(PtaContrato.RUTA_ORDENES)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + t)
				.contentType(MediaType.APPLICATION_JSON)
				.accept(MediaType.APPLICATION_JSON)
				.body(solicitud)
				.exchange((req, res) -> clasificarOrden(res));
		if (r == TokenVencido.INSTANCIA) {
			if (!reintentarToken) {
				return new ResultadoOrden.NoProcesada(FallaPta.NO_DISPONIBLE);
			}
			invalidarToken();
			return enviarOrden(solicitud, obtenerToken(), false);
		}
		return (ResultadoOrden) r;
	}

	private Object clasificarOrden(ConvertibleClientHttpResponse res) throws IOException {
		int status = res.getStatusCode().value();
		if (status == 201 || status == 200) {
			return new ResultadoOrden.Creada(res.bodyTo(OrdenCreada.class).ordenId());
		}
		if (status == 401) {
			return TokenVencido.INSTANCIA;
		}
		ErrorPta error = leerError(res);
		return switch (status) {
			case 409 -> new ResultadoOrden.PlacaConOrdenAbierta(error.ordenId());
			case 422 -> new ResultadoOrden.Rechazada(error.codigo());
			case 429 -> new ResultadoOrden.NoProcesada(FallaPta.LIMITE_EXCEDIDO);
			// Un 503 puede llegar después de que la orden quedó creada (sección 4.2), salvo en mantenimiento.
			case 503 -> PtaContrato.MANTENIMIENTO.equals(error.codigo())
					? new ResultadoOrden.NoProcesada(FallaPta.MANTENIMIENTO)
					: new ResultadoOrden.Incierta("HTTP_503");
			default -> status >= 500
					? new ResultadoOrden.Incierta("HTTP_" + status)
					: new ResultadoOrden.Rechazada("HTTP_" + status);
		};
	}

	/** Ejecuta una consulta con token; si la PTA responde 401 renueva el token una vez. */
	private <T> T conToken(String operacion, Function<String, Respuesta<T>> llamada) {
		try {
			Respuesta<T> r = llamada.apply(obtenerToken());
			if (r.status() != null && r.status().value() == 401) {
				invalidarToken();
				r = llamada.apply(obtenerToken());
			}
			if (r.status() == null) {
				return r.cuerpo();
			}
			throw new PtaException(clasificarFalla(r.status(), r.error()), "PTA " + operacion + " respondió " + r.status().value());
		} catch (ResourceAccessException e) {
			throw new PtaException(FallaPta.NO_DISPONIBLE, "PTA " + operacion + " sin respuesta", e);
		}
	}

	private synchronized String obtenerToken() {
		if (token != null && reloj.instant().isBefore(tokenVence)) {
			return token;
		}
		limitador.adquirir();
		Respuesta<TokenRespuesta> r;
		try {
			r = rest.post()
					.uri(PtaContrato.RUTA_TOKEN)
					.contentType(MediaType.APPLICATION_JSON)
					.accept(MediaType.APPLICATION_JSON)
					.body(new TokenSolicitud(props.clientId(), props.clientSecret()))
					.exchange((req, res) -> res.getStatusCode().is2xxSuccessful()
							? Respuesta.ok(res.bodyTo(TokenRespuesta.class))
							: Respuesta.<TokenRespuesta>error(res.getStatusCode(), leerError(res)));
		} catch (ResourceAccessException e) {
			throw new PtaException(FallaPta.NO_DISPONIBLE, "PTA token sin respuesta", e);
		}
		if (r.status() != null) {
			log.warn("pta POST token status={}", r.status().value());
			throw new PtaException(clasificarFalla(r.status(), r.error()), "PTA token respondió " + r.status().value());
		}
		token = r.cuerpo().accessToken();
		tokenVence = reloj.instant().plusSeconds(Math.max(0, r.cuerpo().expiraEn() - MARGEN_TOKEN_SEGUNDOS));
		return token;
	}

	private synchronized void invalidarToken() {
		token = null;
		tokenVence = Instant.EPOCH;
	}

	private static FallaPta clasificarFalla(HttpStatusCode status, ErrorPta error) {
		if (status.value() == 429) {
			return FallaPta.LIMITE_EXCEDIDO;
		}
		if (error != null && PtaContrato.MANTENIMIENTO.equals(error.codigo())) {
			return FallaPta.MANTENIMIENTO;
		}
		return FallaPta.NO_DISPONIBLE;
	}

	private static ErrorPta leerError(ConvertibleClientHttpResponse res) {
		try {
			ErrorPta e = res.bodyTo(ErrorPta.class);
			return e != null ? e : new ErrorPta(null, null);
		} catch (RuntimeException e) {
			return new ErrorPta(null, null);
		}
	}

	private record Respuesta<T>(T cuerpo, HttpStatusCode status, ErrorPta error) {
		static <T> Respuesta<T> ok(T cuerpo) {
			return new Respuesta<>(cuerpo, null, null);
		}

		static <T> Respuesta<T> error(HttpStatusCode status, ErrorPta error) {
			return new Respuesta<>(null, status, error);
		}
	}

	private enum TokenVencido {
		INSTANCIA
	}
}
