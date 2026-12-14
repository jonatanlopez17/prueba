package co.rodamar.reclamaciones.pta;

/** Datos de una reclamación necesarios para crear su orden. Se leen en una transacción corta. */
public record OrdenPendiente(String id, String numeroReclamacion, String placa, String marca, String ciudad,
		long valorAutorizado, long deducibleCliente, String celularContacto, boolean verificarPta, int intentos) {

	@Override
	public String toString() {
		return "OrdenPendiente[numero=" + numeroReclamacion + ", placa=" + placa + "]";
	}
}
