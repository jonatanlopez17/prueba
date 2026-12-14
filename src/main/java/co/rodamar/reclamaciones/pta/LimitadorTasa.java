package co.rodamar.reclamaciones.pta;

import java.util.concurrent.TimeUnit;

/**
 * Espaciado mínimo entre solicitudes (1 / limitePorSegundo). Es local a la instancia: el límite
 * global se cumple porque solo la instancia líder llama a la PTA (ver BloqueoLider).
 */
public class LimitadorTasa {

	private final long intervaloNanos;
	private long siguientePermitido = System.nanoTime();

	public LimitadorTasa(double solicitudesPorSegundo) {
		this.intervaloNanos = (long) (TimeUnit.SECONDS.toNanos(1) / solicitudesPorSegundo);
	}

	public synchronized void adquirir() {
		long ahora = System.nanoTime();
		long espera = siguientePermitido - ahora;
		if (espera > 0) {
			try {
				TimeUnit.NANOSECONDS.sleep(espera);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new PtaException(FallaPta.NO_DISPONIBLE, "Interrumpido esperando el límite de tasa", e);
			}
		}
		siguientePermitido = Math.max(ahora, siguientePermitido) + intervaloNanos;
	}
}
