package co.rodamar.reclamaciones.vehiculo;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VehiculoRepository extends JpaRepository<Vehiculo, String> {

	@Query("select v from Vehiculo v join fetch v.poliza where v.placa = :placa")
	Optional<Vehiculo> buscarConPoliza(@Param("placa") String placa);

	/**
	 * Bloquea solo la fila del vehículo (no la póliza) para serializar avisos simultáneos del mismo
	 * vehículo, p. ej. dos pérdidas totales. No se usa join fetch a propósito: bloquear la póliza
	 * serializaría los 11.400 taxis de POL-F-7001 durante un pico.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select v from Vehiculo v where v.placa = :placa")
	Optional<Vehiculo> bloquearPorPlaca(@Param("placa") String placa);
}
