package co.rodamar.reclamaciones.reclamacion;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import co.rodamar.reclamaciones.dominio.Amparo;
import co.rodamar.reclamaciones.dominio.EstadoOrden;
import co.rodamar.reclamaciones.dominio.EstadoReclamacion;
import co.rodamar.reclamaciones.dominio.Liquidacion;
import co.rodamar.reclamaciones.dominio.MotivoRechazo;
import co.rodamar.reclamaciones.dominio.TipoPerdida;
import co.rodamar.reclamaciones.seguridad.CifradoConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Aviso de siniestro liquidado. Los datos del conductor y el celular son sensibles
 * (Ley 1581 de 2012): no se devuelven en la API ni se incluyen en toString.
 */
@Entity
@Table(name = "reclamacion")
public class Reclamacion {

	@Id
	private String id;

	@Column(name = "numero_reclamacion", nullable = false, unique = true, length = 12)
	private String numeroReclamacion;

	@Column(name = "idempotency_key", unique = true)
	private UUID idempotencyKey;

	@Column(nullable = false)
	private String placa;

	@Column(name = "poliza_id", nullable = false)
	private String polizaId;

	@Column(nullable = false)
	private LocalDateTime ocurrencia;

	@Column(name = "fecha_aviso", nullable = false)
	private LocalDate fechaAviso;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private Amparo amparo;

	private String ciudad;

	@Column(name = "valor_reparacion")
	private Long valorReparacion;

	@Column(length = 500)
	private String descripcion;

	@Convert(converter = CifradoConverter.class)
	@Column(name = "celular_contacto")
	private String celularContacto;

	@Column(name = "conductor_tipo_documento")
	private String conductorTipoDocumento;

	@Convert(converter = CifradoConverter.class)
	@Column(name = "conductor_documento")
	private String conductorDocumento;

	@Convert(converter = CifradoConverter.class)
	@Column(name = "conductor_nombre")
	private String conductorNombre;

	@Enumerated(EnumType.STRING)
	@Column(name = "tipo_perdida")
	private TipoPerdida tipoPerdida;

	@Column(name = "deducible_aplicado")
	private Long deducibleAplicado;

	@Column(nullable = false)
	private long indemnizacion;

	@Column(name = "aviso_extemporaneo", nullable = false)
	private boolean avisoExtemporaneo;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private EstadoReclamacion estado;

	@Enumerated(EnumType.STRING)
	@Column(name = "motivo_rechazo")
	private MotivoRechazo motivoRechazo;

	@Enumerated(EnumType.STRING)
	@Column(name = "estado_orden")
	private EstadoOrden estadoOrden;

	@Column(name = "orden_id")
	private String ordenId;

	@Column(name = "codigo_taller")
	private String codigoTaller;

	@Column(name = "solicitud_hash", length = 64)
	private String solicitudHash;

	@Column(name = "orden_intentos", nullable = false)
	private int ordenIntentos;

	@Column(name = "orden_proximo_intento")
	private LocalDateTime ordenProximoIntento;

	@Column(name = "orden_verificar_pta", nullable = false)
	private boolean ordenVerificarPta;

	@Column(name = "orden_ultimo_error", length = 60)
	private String ordenUltimoError;

	@Column(name = "creado_en", nullable = false)
	private Instant creadoEn;

	@Version
	private long version;

	protected Reclamacion() {
	}

	/** Datos del aviso tal como llegan del canal, ya validados. */
	public record Aviso(Amparo amparo, LocalDateTime ocurrencia, String ciudad, Long valorReparacion,
			String descripcion, String celularContacto, String conductorTipoDocumento, String conductorDocumento,
			String conductorNombre) {

		@Override
		public String toString() {
			return "Aviso[amparo=" + amparo + ", ocurrencia=" + ocurrencia + "]";
		}
	}

	public static Reclamacion nueva(String numeroReclamacion, UUID idempotencyKey, String placa, String polizaId,
			LocalDate fechaAviso, Aviso aviso, Liquidacion liquidacion, String solicitudHash, Instant ahora) {
		Reclamacion r = new Reclamacion();
		r.id = UUID.randomUUID().toString();
		r.numeroReclamacion = numeroReclamacion;
		r.idempotencyKey = idempotencyKey;
		r.placa = placa;
		r.polizaId = polizaId;
		r.fechaAviso = fechaAviso;
		r.amparo = aviso.amparo();
		r.ocurrencia = aviso.ocurrencia();
		r.ciudad = aviso.ciudad();
		r.valorReparacion = aviso.valorReparacion();
		r.descripcion = aviso.descripcion();
		r.celularContacto = aviso.celularContacto();
		r.conductorTipoDocumento = aviso.conductorTipoDocumento();
		r.conductorDocumento = aviso.conductorDocumento();
		r.conductorNombre = aviso.conductorNombre();
		r.estado = liquidacion.estado();
		r.motivoRechazo = liquidacion.motivoRechazo();
		r.tipoPerdida = liquidacion.tipoPerdida();
		r.deducibleAplicado = liquidacion.deducibleAplicado();
		r.indemnizacion = liquidacion.indemnizacion();
		r.avisoExtemporaneo = liquidacion.avisoExtemporaneo();
		r.estadoOrden = liquidacion.estadoOrden();
		r.solicitudHash = solicitudHash;
		r.creadoEn = ahora;
		return r;
	}

	public String getId() {
		return id;
	}

	public String getNumeroReclamacion() {
		return numeroReclamacion;
	}

	public UUID getIdempotencyKey() {
		return idempotencyKey;
	}

	public String getPlaca() {
		return placa;
	}

	public String getPolizaId() {
		return polizaId;
	}

	public LocalDateTime getOcurrencia() {
		return ocurrencia;
	}

	public LocalDate getFechaAviso() {
		return fechaAviso;
	}

	public Amparo getAmparo() {
		return amparo;
	}

	public String getCiudad() {
		return ciudad;
	}

	public Long getValorReparacion() {
		return valorReparacion;
	}

	public String getDescripcion() {
		return descripcion;
	}

	public String getCelularContacto() {
		return celularContacto;
	}

	public TipoPerdida getTipoPerdida() {
		return tipoPerdida;
	}

	public Long getDeducibleAplicado() {
		return deducibleAplicado;
	}

	public long getIndemnizacion() {
		return indemnizacion;
	}

	public boolean isAvisoExtemporaneo() {
		return avisoExtemporaneo;
	}

	public EstadoReclamacion getEstado() {
		return estado;
	}

	public MotivoRechazo getMotivoRechazo() {
		return motivoRechazo;
	}

	public EstadoOrden getEstadoOrden() {
		return estadoOrden;
	}

	public String getOrdenId() {
		return ordenId;
	}

	public String getCodigoTaller() {
		return codigoTaller;
	}

	public Instant getCreadoEn() {
		return creadoEn;
	}

	// --- Ciclo de vida de la orden en la PTA (solo lo usa el procesador de órdenes) ---

	/** Se marca ANTES de enviar un POST a la PTA: si el resultado se pierde, el siguiente intento consulta primero. */
	public void marcarVerificacionPta() {
		this.ordenVerificarPta = true;
	}

	public void registrarOrdenCreada(String ordenId, String codigoTaller) {
		this.estadoOrden = EstadoOrden.CREADA;
		this.ordenId = ordenId;
		this.codigoTaller = codigoTaller;
		this.ordenProximoIntento = null;
		this.ordenUltimoError = null;
	}

	public void enviarARevisionManual(String motivo) {
		this.estadoOrden = EstadoOrden.REVISION_MANUAL;
		this.ordenProximoIntento = null;
		this.ordenUltimoError = motivo;
	}

	/**
	 * Reprograma el envío. contarIntento es falso cuando la falla no es del envío en sí
	 * (mantenimiento programado o límite de solicitudes) y no debe acercar la orden a revisión manual.
	 */
	public void reprogramarOrden(LocalDateTime proximoIntento, String error, boolean contarIntento) {
		if (contarIntento) {
			this.ordenIntentos++;
		}
		this.ordenProximoIntento = proximoIntento;
		this.ordenUltimoError = error;
	}

	public String getSolicitudHash() {
		return solicitudHash;
	}

	public int getOrdenIntentos() {
		return ordenIntentos;
	}

	public LocalDateTime getOrdenProximoIntento() {
		return ordenProximoIntento;
	}

	public boolean isOrdenVerificarPta() {
		return ordenVerificarPta;
	}

	public String getOrdenUltimoError() {
		return ordenUltimoError;
	}

	@Override
	public String toString() {
		return "Reclamacion[numero=" + numeroReclamacion + ", placa=" + placa + ", estado=" + estado + "]";
	}
}
