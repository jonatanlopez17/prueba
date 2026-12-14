package co.rodamar.reclamaciones.poliza;

import java.time.LocalDate;

import co.rodamar.reclamaciones.dominio.Plan;
import co.rodamar.reclamaciones.dominio.TipoPoliza;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "poliza")
public class Poliza {

	@Id
	private String id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private Plan plan;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private TipoPoliza tipo;

	@Column(nullable = false)
	private String tomador;

	@Column(name = "inicio_vigencia", nullable = false)
	private LocalDate inicioVigencia;

	@Column(name = "fin_vigencia", nullable = false)
	private LocalDate finVigencia;

	protected Poliza() {
	}

	public String getId() {
		return id;
	}

	public Plan getPlan() {
		return plan;
	}

	public TipoPoliza getTipo() {
		return tipo;
	}

	public String getTomador() {
		return tomador;
	}

	public LocalDate getInicioVigencia() {
		return inicioVigencia;
	}

	public LocalDate getFinVigencia() {
		return finVigencia;
	}
}
