package co.rodamar.reclamaciones.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Exige "Authorization: Bearer <token de canal>" en todos los endpoints de negocio.
 * Compara resúmenes SHA-256 en tiempo constante para no filtrar información por tiempos.
 */
@Component
public class TokenCanalFilter extends OncePerRequestFilter {

	private static final String PREFIJO = "Bearer ";

	private final List<byte[]> resumenesValidos;
	private final boolean simuladorPta;

	public TokenCanalFilter(CanalProperties properties,
			@Value("${pta-simulador.habilitado:false}") boolean simuladorPta) {
		this.simuladorPta = simuladorPta;
		this.resumenesValidos = properties.tokens().stream()
				.filter(t -> t != null && !t.isBlank())
				.map(t -> sha256(t.trim()))
				.toList();
		if (resumenesValidos.isEmpty()) {
			throw new IllegalStateException("No hay tokens de canal configurados (CANAL_TOKENS)");
		}
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String uri = request.getRequestURI();
		// El simulador de la PTA (solo local/pruebas) tiene su propia autenticación por token de la PTA.
		return uri.startsWith("/actuator/health") || (simuladorPta && uri.startsWith("/pta/"));
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String encabezado = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (encabezado == null || !encabezado.startsWith(PREFIJO) || !esValido(encabezado.substring(PREFIJO.length()))) {
			response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
			response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
			response.setCharacterEncoding(StandardCharsets.UTF_8.name());
			response.getWriter().write(
					"{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401,\"detail\":\"Token de canal ausente o inválido\"}");
			return;
		}
		chain.doFilter(request, response);
	}

	private boolean esValido(String token) {
		byte[] recibido = sha256(token.trim());
		boolean valido = false;
		for (byte[] esperado : resumenesValidos) {
			valido |= MessageDigest.isEqual(esperado, recibido);
		}
		return valido;
	}

	private static byte[] sha256(String valor) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
