CREATE TABLE poliza (
    id                    VARCHAR(20)  PRIMARY KEY,
    tipo                  VARCHAR(10)  NOT NULL CHECK (tipo IN ('FAMILIAR', 'COLECTIVA')),
    tomador               VARCHAR(120) NOT NULL,
    inicio_vigencia       DATE         NOT NULL,
    fin_vigencia          DATE         NOT NULL,
    porcentaje_reembolso  SMALLINT     NOT NULL CHECK (porcentaje_reembolso BETWEEN 0 AND 100),
    deducible_anual       BIGINT       NOT NULL CHECK (deducible_anual >= 0),
    tope_anual_asegurado  BIGINT       NOT NULL CHECK (tope_anual_asegurado > 0),
    CONSTRAINT ck_poliza_vigencia CHECK (fin_vigencia >= inicio_vigencia)
);

CREATE TABLE asegurado (
    id                VARCHAR(20)  PRIMARY KEY,
    poliza_id         VARCHAR(20)  NOT NULL REFERENCES poliza (id),
    tipo_documento    VARCHAR(5)   NOT NULL,
    numero_documento  TEXT         NOT NULL,
    nombre            VARCHAR(120) NOT NULL,
    parentesco        VARCHAR(15)  NOT NULL,
    estado            VARCHAR(10)  NOT NULL CHECK (estado IN ('ACTIVO', 'RETIRADO')),
    banco             VARCHAR(10)  NOT NULL,
    tipo_cuenta       VARCHAR(10)  NOT NULL CHECK (tipo_cuenta IN ('AHORROS', 'CORRIENTE')),
    numero_cuenta     TEXT         NOT NULL
);

CREATE SEQUENCE reembolso_seq START WITH 9;

CREATE TABLE reembolso (
    id                  VARCHAR(20) PRIMARY KEY,
    asegurado_id        VARCHAR(20) NOT NULL REFERENCES asegurado (id),
    fecha_atencion      DATE        NOT NULL,
    fecha_solicitud     DATE        NOT NULL,
    tipo_gasto          VARCHAR(15) NOT NULL CHECK (tipo_gasto IN ('CONSULTA', 'EXAMEN', 'MEDICAMENTO', 'HOSPITALIZACION')),
    numero_factura      VARCHAR(30) NOT NULL,
    nit_emisor          VARCHAR(20),
    valor_factura       BIGINT      NOT NULL CHECK (valor_factura > 0),
    diagnostico_cie10   TEXT,
    anio_poliza_desde   DATE,
    valor_deducible     BIGINT      NOT NULL CHECK (valor_deducible >= 0),
    valor_reembolsado   BIGINT      NOT NULL CHECK (valor_reembolsado >= 0),
    estado              VARCHAR(10) NOT NULL CHECK (estado IN ('APROBADO', 'RECHAZADO')),
    motivo_rechazo      VARCHAR(30) CHECK (motivo_rechazo IN ('ASEGURADO_NO_ACTIVO', 'FUERA_DE_VIGENCIA', 'FUERA_DE_PLAZO')),
    estado_pago         VARCHAR(10) NOT NULL CHECK (estado_pago IN ('NO_APLICA', 'PENDIENTE', 'ENVIADA')),
    orden_pago          VARCHAR(40),
    clave_idempotencia  UUID,
    hash_solicitud      CHAR(64),
    creado_en           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_reembolso_motivo  CHECK ((estado = 'RECHAZADO') = (motivo_rechazo IS NOT NULL)),
    CONSTRAINT ck_reembolso_valores CHECK (valor_deducible + valor_reembolsado <= valor_factura)
);

-- Idempotencia persistente: la misma clave nunca crea dos reembolsos, en cualquier instancia.
CREATE UNIQUE INDEX ux_reembolso_clave_idempotencia ON reembolso (clave_idempotencia);

-- Una factura no se aprueba dos veces aunque llegue con otra Idempotency-Key (INC-8834).
CREATE UNIQUE INDEX ux_reembolso_factura_aprobada ON reembolso (nit_emisor, numero_factura)
    WHERE estado = 'APROBADO';

CREATE TABLE acumulado_deducible (
    ambito               VARCHAR(10) NOT NULL CHECK (ambito IN ('POLIZA', 'ASEGURADO')),
    ambito_id            VARCHAR(20) NOT NULL,
    anio_poliza_desde    DATE        NOT NULL,
    deducible_consumido  BIGINT      NOT NULL DEFAULT 0 CHECK (deducible_consumido >= 0),
    actualizado_en       TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (ambito, ambito_id, anio_poliza_desde)
);

CREATE TABLE acumulado_asegurado (
    asegurado_id       VARCHAR(20) NOT NULL REFERENCES asegurado (id),
    anio_poliza_desde  DATE        NOT NULL,
    reembolsado        BIGINT      NOT NULL DEFAULT 0 CHECK (reembolsado >= 0),
    actualizado_en     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (asegurado_id, anio_poliza_desde)
);

CREATE TABLE pago_pendiente (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    reembolso_id        VARCHAR(20) NOT NULL UNIQUE REFERENCES reembolso (id),
    asegurado_id        VARCHAR(20) NOT NULL REFERENCES asegurado (id),
    referencia_cliente  VARCHAR(20) NOT NULL UNIQUE CHECK (referencia_cliente ~ '^[A-Za-z0-9]{1,20}$'),
    valor               BIGINT      NOT NULL CHECK (valor > 0),
    concepto            VARCHAR(40) NOT NULL,
    estado              VARCHAR(10) NOT NULL CHECK (estado IN ('PENDIENTE', 'VERIFICAR', 'ENVIADA', 'FALLIDA')),
    intentos            INT         NOT NULL DEFAULT 0,
    proximo_intento_en  TIMESTAMPTZ NOT NULL DEFAULT now(),
    orden_id            VARCHAR(40),
    ultimo_error        VARCHAR(200),
    creado_en           TIMESTAMPTZ NOT NULL DEFAULT now(),
    actualizado_en      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_pago_pendiente_por_enviar ON pago_pendiente (proximo_intento_en)
    WHERE estado IN ('PENDIENTE', 'VERIFICAR');

CREATE TABLE control_envio_spt (
    id             SMALLINT    PRIMARY KEY CHECK (id = 1),
    ventana_desde  TIMESTAMPTZ NOT NULL
);
INSERT INTO control_envio_spt (id, ventana_desde) VALUES (1, '-infinity');
