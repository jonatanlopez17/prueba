package co.rodamar.reclamaciones.pta;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Bloqueo con vencimiento en la tabla bloqueo_tarea. Solo la instancia que lo tiene envía órdenes,
 * así el límite de 2 solicitudes/s de la PTA se cumple entre las 4 instancias. Si la líder se
 * reinicia, otra toma el bloqueo cuando vence.
 */
@Component
public class BloqueoLider {

	private final JdbcTemplate jdbc;
	private final Clock reloj;
	private final String instancia = UUID.randomUUID().toString();

	public BloqueoLider(JdbcTemplate jdbc, Clock reloj) {
		this.jdbc = jdbc;
		this.reloj = reloj;
	}

	/** Adquiere o renueva el bloqueo. Es atómico: un solo UPDATE condicionado. */
	public boolean adquirir(String nombre, Duration vigencia) {
		LocalDateTime ahora = LocalDateTime.now(reloj);
		int filas = jdbc.update(
				"UPDATE bloqueo_tarea SET dueno = ?, hasta = ? WHERE nombre = ? AND (hasta < ? OR dueno = ?)",
				instancia, Timestamp.valueOf(ahora.plus(vigencia)), nombre, Timestamp.valueOf(ahora), instancia);
		return filas == 1;
	}

	public void liberar(String nombre) {
		jdbc.update("UPDATE bloqueo_tarea SET dueno = NULL, hasta = ? WHERE nombre = ? AND dueno = ?",
				Timestamp.valueOf(LocalDateTime.of(1970, 1, 1, 0, 0)), nombre, instancia);
	}

	public String instancia() {
		return instancia;
	}
}
