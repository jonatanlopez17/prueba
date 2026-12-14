-- Parte 2: órdenes en la PTA mediante bandeja de salida (outbox) e idempotencia con huella.

-- HMAC-SHA256 de la solicitud original: un reenvío con la misma clave y otro cuerpo se rechaza.
ALTER TABLE reclamacion ADD COLUMN solicitud_hash VARCHAR(64);

-- Estado del envío de la orden a la PTA.
ALTER TABLE reclamacion ADD COLUMN orden_intentos INTEGER DEFAULT 0 NOT NULL;
ALTER TABLE reclamacion ADD COLUMN orden_proximo_intento TIMESTAMP;
-- Verdadero desde antes del primer POST /pta/v1/ordenes: el siguiente intento consulta primero
-- GET /pta/v1/ordenes?numeroReclamacion=... para no duplicar si la orden quedó creada.
ALTER TABLE reclamacion ADD COLUMN orden_verificar_pta BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE reclamacion ADD COLUMN orden_ultimo_error VARCHAR(60);

CREATE INDEX ix_reclamacion_orden_pendiente ON reclamacion (estado_orden, orden_proximo_intento);

-- Bloqueo con vencimiento para que una sola instancia hable con la PTA (límite de 2 solicitudes/s).
CREATE TABLE bloqueo_tarea (
    nombre  VARCHAR(40) PRIMARY KEY,
    dueno   VARCHAR(60),
    hasta   TIMESTAMP   NOT NULL
);

INSERT INTO bloqueo_tarea (nombre, dueno, hasta) VALUES ('ordenes-pta', NULL, TIMESTAMP '1970-01-01 00:00:00');
