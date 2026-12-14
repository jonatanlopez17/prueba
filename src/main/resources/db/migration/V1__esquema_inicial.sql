-- Esquema del servicio de reclamaciones. SQL compatible con PostgreSQL y con H2 en modo PostgreSQL.

CREATE TABLE poliza (
    id               VARCHAR(20)  PRIMARY KEY,
    plan             VARCHAR(20)  NOT NULL CHECK (plan IN ('TOTAL', 'PERDIDAS_TOTALES')),
    tipo             VARCHAR(20)  NOT NULL CHECK (tipo IN ('INDIVIDUAL', 'FLOTA')),
    tomador          VARCHAR(200) NOT NULL,
    inicio_vigencia  DATE         NOT NULL,
    fin_vigencia     DATE         NOT NULL,
    CONSTRAINT ck_poliza_vigencia CHECK (fin_vigencia >= inicio_vigencia)
);

CREATE TABLE vehiculo (
    placa                  VARCHAR(6)   PRIMARY KEY,
    poliza_id              VARCHAR(20)  NOT NULL REFERENCES poliza (id),
    marca                  VARCHAR(40)  NOT NULL,
    linea                  VARCHAR(80)  NOT NULL,
    modelo                 INTEGER      NOT NULL,
    ciudad_circulacion     VARCHAR(80)  NOT NULL,
    tipo_documento         VARCHAR(5)   NOT NULL,
    -- Dato sensible (Ley 1581). Tamaño previsto para almacenarlo cifrado.
    documento_propietario  VARCHAR(512) NOT NULL,
    valor_asegurado        BIGINT       NOT NULL CHECK (valor_asegurado > 0),
    valor_comercial        BIGINT       NOT NULL CHECK (valor_comercial > 0)
);

CREATE INDEX ix_vehiculo_poliza ON vehiculo (poliza_id);

CREATE SEQUENCE seq_numero_reclamacion START WITH 1000 INCREMENT BY 1;

CREATE TABLE reclamacion (
    id                        VARCHAR(36)  PRIMARY KEY,
    numero_reclamacion        VARCHAR(12)  NOT NULL CHECK (CHAR_LENGTH(numero_reclamacion) = 12 AND numero_reclamacion LIKE 'RDM%'),
    idempotency_key           UUID,
    placa                     VARCHAR(6)   NOT NULL REFERENCES vehiculo (placa),
    poliza_id                 VARCHAR(20)  NOT NULL REFERENCES poliza (id),
    ocurrencia                TIMESTAMP    NOT NULL,
    fecha_aviso               DATE         NOT NULL,
    amparo                    VARCHAR(10)  NOT NULL CHECK (amparo IN ('DANOS', 'HURTO')),
    ciudad                    VARCHAR(80),
    valor_reparacion          BIGINT       CHECK (valor_reparacion > 0),
    descripcion               VARCHAR(500),
    -- Datos sensibles (Ley 1581). Tamaño previsto para almacenarlos cifrados.
    celular_contacto          VARCHAR(512),
    conductor_tipo_documento  VARCHAR(5),
    conductor_documento       VARCHAR(512),
    conductor_nombre          VARCHAR(512),
    tipo_perdida              VARCHAR(10)  CHECK (tipo_perdida IN ('PARCIAL', 'TOTAL')),
    deducible_aplicado        BIGINT       CHECK (deducible_aplicado >= 0),
    indemnizacion             BIGINT       NOT NULL CHECK (indemnizacion >= 0),
    aviso_extemporaneo        BOOLEAN      NOT NULL,
    estado                    VARCHAR(10)  NOT NULL CHECK (estado IN ('APROBADO', 'RECHAZADO')),
    motivo_rechazo            VARCHAR(40)  CHECK (motivo_rechazo IN ('POLIZA_NO_VIGENTE', 'VEHICULO_CON_PERDIDA_TOTAL', 'PERDIDA_PARCIAL_NO_CUBIERTA')),
    estado_orden              VARCHAR(20)  CHECK (estado_orden IN ('NO_APLICA', 'PENDIENTE', 'CREADA', 'REVISION_MANUAL')),
    orden_id                  VARCHAR(40),
    codigo_taller             VARCHAR(20),
    creado_en                 TIMESTAMP    NOT NULL,
    version                   BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_reclamacion_numero UNIQUE (numero_reclamacion),
    CONSTRAINT uq_reclamacion_idempotency UNIQUE (idempotency_key),
    CONSTRAINT ck_reclamacion_rechazo CHECK (
        (estado = 'RECHAZADO' AND motivo_rechazo IS NOT NULL AND indemnizacion = 0)
        OR (estado = 'APROBADO' AND motivo_rechazo IS NULL AND tipo_perdida IS NOT NULL))
);

-- Única consulta de reglas sobre reclamaciones: pérdida total aprobada por placa.
CREATE INDEX ix_reclamacion_placa_perdida ON reclamacion (placa, tipo_perdida, estado);
CREATE INDEX ix_reclamacion_poliza ON reclamacion (poliza_id);
