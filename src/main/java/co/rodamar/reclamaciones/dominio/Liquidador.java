package co.rodamar.reclamaciones.dominio;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Component;

/**
 * Reglas de liquidación de la sección 4.3. Es una función pura: no consulta la base de datos
 * ni el reloj, por lo que cada regla se prueba de forma aislada.
 *
 * <p>Orden de evaluación (coherente con los datos semilla R-0004, R-0005 y R-0006):
 * <ol>
 * <li>Vigencia: la ocurrencia debe estar entre inicio y fin de vigencia, ambos incluidos.</li>
 * <li>Pérdida total previa: si el vehículo ya tuvo una pérdida total aprobada con ocurrencia
 * anterior, se rechaza.</li>
 * <li>Clasificación de la pérdida y cobertura del plan.</li>
 * <li>Deducible e indemnización.</li>
 * </ol>
 *
 * <p>Nunca se consulta ni se descuenta el valor asegurado "disponible" de la póliza: las pérdidas
 * parciales no lo reducen (causa raíz del incidente del 12-nov-2026).
 */
@Component
public class Liquidador {

	public static final int DIAS_PLAZO_AVISO = 3;
	public static final long DEDUCIBLE_MINIMO_PARCIAL = 1_000_000L;

	public Liquidacion liquidar(DatosLiquidacion d) {
		LocalDate fechaOcurrencia = d.ocurrencia().toLocalDate();
		boolean extemporaneo = esExtemporaneo(fechaOcurrencia, d.fechaAviso());

		if (fechaOcurrencia.isBefore(d.inicioVigencia()) || fechaOcurrencia.isAfter(d.finVigencia())) {
			return Liquidacion.rechazo(MotivoRechazo.POLIZA_NO_VIGENTE, null, extemporaneo);
		}

		boolean perdidaTotalAnterior = d.ocurrenciaPerdidaTotalPrevia()
				.map(previa -> d.ocurrencia().isAfter(previa))
				.orElse(false);
		if (perdidaTotalAnterior) {
			return Liquidacion.rechazo(MotivoRechazo.VEHICULO_CON_PERDIDA_TOTAL, null, extemporaneo);
		}

		TipoPerdida tipo = clasificar(d.amparo(), d.valorReparacion(), d.valorComercial());
		if (tipo == TipoPerdida.PARCIAL && d.plan() == Plan.PERDIDAS_TOTALES) {
			return Liquidacion.rechazo(MotivoRechazo.PERDIDA_PARCIAL_NO_CUBIERTA, TipoPerdida.PARCIAL, extemporaneo);
		}

		return tipo == TipoPerdida.PARCIAL
				? liquidarParcial(d.valorReparacion(), extemporaneo)
				: liquidarTotal(d.valorComercial(), d.valorAsegurado(), extemporaneo);
	}

	/** El aviso es oportuno si llega dentro de los 3 días calendario siguientes a la ocurrencia. */
	public static boolean esExtemporaneo(LocalDate ocurrencia, LocalDate aviso) {
		return ChronoUnit.DAYS.between(ocurrencia, aviso) > DIAS_PLAZO_AVISO;
	}

	/**
	 * Pérdida total si reparación >= 75 % del valor comercial. Se compara en enteros
	 * (reparación * 4 >= comercial * 3) para evitar errores de redondeo.
	 */
	public static TipoPerdida clasificar(Amparo amparo, Long valorReparacion, long valorComercial) {
		if (amparo == Amparo.HURTO) {
			return TipoPerdida.TOTAL;
		}
		return Math.multiplyExact(valorReparacion, 4L) >= Math.multiplyExact(valorComercial, 3L)
				? TipoPerdida.TOTAL
				: TipoPerdida.PARCIAL;
	}

	/** Valor mínimo de reparación que se clasifica como pérdida total: techo del 75 % del valor comercial. */
	public static long umbralPerdidaTotal(long valorComercial) {
		return Math.ceilDiv(Math.multiplyExact(valorComercial, 3L), 4L);
	}

	private static Liquidacion liquidarParcial(long valorReparacion, boolean extemporaneo) {
		long deducible = Math.max(diezPorCiento(valorReparacion), DEDUCIBLE_MINIMO_PARCIAL);
		long aplicado = Math.min(deducible, valorReparacion);
		long indemnizacion = valorReparacion - aplicado;
		EstadoOrden orden = indemnizacion > 0 ? EstadoOrden.PENDIENTE : EstadoOrden.NO_APLICA;
		return new Liquidacion(EstadoReclamacion.APROBADO, null, TipoPerdida.PARCIAL, aplicado, indemnizacion,
				extemporaneo, orden);
	}

	private static Liquidacion liquidarTotal(long valorComercial, long valorAsegurado, boolean extemporaneo) {
		long base = Math.min(valorComercial, valorAsegurado);
		long deducible = diezPorCiento(base);
		return new Liquidacion(EstadoReclamacion.APROBADO, null, TipoPerdida.TOTAL, deducible, base - deducible,
				extemporaneo, EstadoOrden.NO_APLICA);
	}

	/** 10 % redondeado al peso más cercano (mitad hacia arriba). */
	static long diezPorCiento(long valor) {
		return (valor + 5L) / 10L;
	}
}
