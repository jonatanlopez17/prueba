package co.rodamar.reclamaciones.soporte;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

/** Reloj de prueba que se puede adelantar para simular el paso del tiempo entre reintentos. */
public class RelojAjustable extends Clock {

	private volatile Instant ahora;
	private final ZoneId zona;

	public RelojAjustable(Instant inicio, ZoneId zona) {
		this.ahora = inicio;
		this.zona = zona;
	}

	public void adelantar(Duration d) {
		ahora = ahora.plus(d);
	}

	public void fijar(Instant instante) {
		ahora = instante;
	}

	@Override
	public ZoneId getZone() {
		return zona;
	}

	@Override
	public Clock withZone(ZoneId zone) {
		return new RelojAjustable(ahora, zone);
	}

	@Override
	public Instant instant() {
		return ahora;
	}
}
