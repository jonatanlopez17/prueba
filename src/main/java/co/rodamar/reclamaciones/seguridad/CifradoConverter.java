package co.rodamar.reclamaciones.seguridad;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import org.springframework.stereotype.Component;

/**
 * Cifra y descifra de forma transparente las columnas sensibles. Hibernate obtiene este
 * convertidor del contenedor de Spring, por eso puede recibir el Cifrador por constructor.
 */
@Component
@Converter
public class CifradoConverter implements AttributeConverter<String, String> {

	private final Cifrador cifrador;

	public CifradoConverter(Cifrador cifrador) {
		this.cifrador = cifrador;
	}

	@Override
	public String convertToDatabaseColumn(String valor) {
		return cifrador.cifrar(valor);
	}

	@Override
	public String convertToEntityAttribute(String valor) {
		return cifrador.descifrar(valor);
	}
}
