CREATE TABLE solicitudes_idempotentes_alumno (
    solicitante VARCHAR(150) NOT NULL,
    clave VARCHAR(200) NOT NULL,
    huella CHAR(64) NOT NULL,
    estado_http SMALLINT,
    respuesta_json TEXT,
    location VARCHAR(256),
    creada_en TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_solicitud_idempotente PRIMARY KEY (solicitante, clave),
    CONSTRAINT ck_solicitud_idempotente_respuesta CHECK (
        (estado_http IS NULL AND respuesta_json IS NULL AND location IS NULL)
        OR (estado_http = 201 AND respuesta_json IS NOT NULL AND location IS NOT NULL)
    )
);
