package co.rodamar.reclamaciones.reclamacion;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.rodamar.reclamaciones.dominio.EstadoOrden;
import co.rodamar.reclamaciones.dominio.EstadoReclamacion;
import co.rodamar.reclamaciones.dominio.TipoPerdida;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReclamacionRepository extends JpaRepository<Reclamacion, String> {

	Optional<Reclamacion> findByIdempotencyKey(UUID idempotencyKey);

	/**
	 * Ocurrencia de la primera pérdida total aprobada del vehículo. Consulta por placa (pocas filas,
	 * índice ix_reclamacion_placa_perdida): nunca se agregan las reclamaciones de toda la póliza.
	 */
	@Query("""
			select min(r.ocurrencia) from Reclamacion r
			where r.placa = :placa and r.tipoPerdida = :tipo and r.estado = :estado""")
	Optional<LocalDateTime> primeraOcurrencia(@Param("placa") String placa, @Param("tipo") TipoPerdida tipo,
			@Param("estado") EstadoReclamacion estado);

	default Optional<LocalDateTime> primeraPerdidaTotalAprobada(String placa) {
		return primeraOcurrencia(placa, TipoPerdida.TOTAL, EstadoReclamacion.APROBADO);
	}

	/** Bandeja de salida: reclamaciones cuya orden falta crear en la PTA y ya pueden intentarse. */
	@Query("""
			select r.id from Reclamacion r
			where r.estadoOrden = :estado and (r.ordenProximoIntento is null or r.ordenProximoIntento <= :ahora)
			order by r.creadoEn""")
	List<String> idsConOrden(@Param("estado") EstadoOrden estado, @Param("ahora") LocalDateTime ahora, Pageable pagina);

	@Query(value = "select nextval('seq_numero_reclamacion')", nativeQuery = true)
	long siguienteNumero();
}
