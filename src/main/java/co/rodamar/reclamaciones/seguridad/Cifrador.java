package co.rodamar.reclamaciones.seguridad;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

/**
 * Cifrado de datos personales en reposo (Ley 1581) con AES-256-GCM.
 * Formato: "v1:" + Base64(IV de 12 bytes || texto cifrado || etiqueta de 16 bytes).
 * El prefijo de versión permite rotar la clave sin reescribir todo de una vez.
 */
@Component
public class Cifrador {

	private static final String PREFIJO = "v1:";
	private static final int IV_BYTES = 12;
	private static final int TAG_BITS = 128;

	private final SecretKeySpec claveCifrado;
	private final SecretKeySpec claveHuella;
	private final SecureRandom aleatorio = new SecureRandom();

	public Cifrador(CifradoProperties properties) {
		byte[] clave = Base64.getDecoder().decode(properties.clave());
		if (clave.length != 32) {
			throw new IllegalStateException("CIFRADO_CLAVE debe ser de 32 bytes en Base64 (AES-256)");
		}
		this.claveCifrado = new SecretKeySpec(clave, "AES");
		// Clave derivada e independiente para HMAC: no se reutiliza la misma clave en dos algoritmos.
		this.claveHuella = new SecretKeySpec(sha256(concatenar("huella-solicitud".getBytes(StandardCharsets.UTF_8), clave)),
				"HmacSHA256");
	}

	public String cifrar(String textoPlano) {
		if (textoPlano == null) {
			return null;
		}
		try {
			byte[] iv = new byte[IV_BYTES];
			aleatorio.nextBytes(iv);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, claveCifrado, new GCMParameterSpec(TAG_BITS, iv));
			byte[] cifrado = cipher.doFinal(textoPlano.getBytes(StandardCharsets.UTF_8));
			return PREFIJO + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + cifrado.length)
					.put(iv).put(cifrado).array());
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("No se pudo cifrar", e);
		}
	}

	public String descifrar(String almacenado) {
		if (almacenado == null) {
			return null;
		}
		if (!almacenado.startsWith(PREFIJO)) {
			throw new IllegalStateException("Valor cifrado con formato desconocido");
		}
		try {
			byte[] datos = Base64.getDecoder().decode(almacenado.substring(PREFIJO.length()));
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, claveCifrado, new GCMParameterSpec(TAG_BITS, datos, 0, IV_BYTES));
			return new String(cipher.doFinal(datos, IV_BYTES, datos.length - IV_BYTES), StandardCharsets.UTF_8);
		} catch (GeneralSecurityException | IllegalArgumentException e) {
			throw new IllegalStateException("No se pudo descifrar (clave incorrecta o dato alterado)", e);
		}
	}

	/** HMAC-SHA256 en hexadecimal. Con clave, para que no se pueda adivinar un documento probando valores. */
	public String huella(String valor) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(claveHuella);
			return HexFormat.of().formatHex(mac.doFinal(valor.getBytes(StandardCharsets.UTF_8)));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	private static byte[] sha256(byte[] valor) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(valor);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	private static byte[] concatenar(byte[] a, byte[] b) {
		return ByteBuffer.allocate(a.length + b.length).put(a).put(b).array();
	}
}
