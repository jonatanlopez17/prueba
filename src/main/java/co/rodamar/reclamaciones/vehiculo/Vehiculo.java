package co.rodamar.reclamaciones.vehiculo;

import co.rodamar.reclamaciones.poliza.Poliza;
import co.rodamar.reclamaciones.seguridad.CifradoConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Vehículo asegurado. El documento del propietario es un dato sensible: no se expone en la API
 * ni se escribe en logs (toString no lo incluye).
 */
@Entity
@Table(name = "vehiculo")
public class Vehiculo {

	@Id
	private String placa;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "poliza_id", nullable = false)
	private Poliza poliza;

	@Column(nullable = false)
	private String marca;

	@Column(nullable = false)
	private String linea;

	@Column(nullable = false)
	private int modelo;

	@Column(name = "ciudad_circulacion", nullable = false)
	private String ciudadCirculacion;

	@Column(name = "tipo_documento", nullable = false)
	private String tipoDocumento;

	@Convert(converter = CifradoConverter.class)
	@Column(name = "documento_propietario", nullable = false)
	private String documentoPropietario;

	@Column(name = "valor_asegurado", nullable = false)
	private long valorAsegurado;

	@Column(name = "valor_comercial", nullable = false)
	private long valorComercial;

	protected Vehiculo() {
	}

	public String getPlaca() {
		return placa;
	}

	public Poliza getPoliza() {
		return poliza;
	}

	public String getMarca() {
		return marca;
	}

	public String getLinea() {
		return linea;
	}

	public int getModelo() {
		return modelo;
	}

	public String getCiudadCirculacion() {
		return ciudadCirculacion;
	}

	public long getValorAsegurado() {
		return valorAsegurado;
	}

	public long getValorComercial() {
		return valorComercial;
	}

	@Override
	public String toString() {
		return "Vehiculo[placa=" + placa + "]";
	}
}
