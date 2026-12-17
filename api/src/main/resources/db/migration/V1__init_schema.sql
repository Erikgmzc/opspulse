-- OpsPulse - V1: Esquema inicial de monitorización e incidencias

CREATE SEQUENCE IF NOT EXISTS incident_number_seq START 1001;

-- 1. Usuarios y roles (RBAC)
CREATE TABLE app_users (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    username      VARCHAR(60)  NOT NULL UNIQUE,
    email         VARCHAR(150) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(20)  NOT NULL CHECK (role IN ('ADMIN', 'AGENT', 'VIEWER')),
    is_active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- 2. Servicios / integraciones monitorizadas
CREATE TABLE services (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code            VARCHAR(50)  NOT NULL UNIQUE,
    name            VARCHAR(120) NOT NULL,
    description     TEXT,
    endpoint_url    VARCHAR(255),
    error_threshold INT          NOT NULL DEFAULT 3 CHECK (error_threshold >= 1),
    window_minutes  INT          NOT NULL DEFAULT 10 CHECK (window_minutes >= 1),
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- 3. Eventos recibidos desde integraciones (o el simulador Python)
CREATE TABLE integration_events (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    service_id       UUID         NOT NULL REFERENCES services(id) ON DELETE RESTRICT,
    trace_id         VARCHAR(128) NOT NULL,
    event_type       VARCHAR(30)  NOT NULL CHECK (
        event_type IN ('SUCCESS', 'WARNING', 'ERROR', 'TIMEOUT', 'INVALID_PAYLOAD')
    ),
    http_status      INT          CHECK (http_status IS NULL OR http_status BETWEEN 100 AND 599),
    latency_ms       INT          CHECK (latency_ms IS NULL OR latency_ms >= 0),
    message          TEXT         NOT NULL,
    payload_snapshot JSONB,
    occurred_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_events_service_occurred ON integration_events (service_id, occurred_at DESC);
CREATE INDEX idx_events_trace_id ON integration_events (trace_id);

-- 4. Incidencias / tickets operativos
CREATE TABLE incidents (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ticket_code      VARCHAR(20)  NOT NULL UNIQUE
                                  DEFAULT ('OPS-' || nextval('incident_number_seq')::text),
    service_id       UUID         NOT NULL REFERENCES services(id) ON DELETE RESTRICT,
    title            VARCHAR(200) NOT NULL,
    description      TEXT,
    severity         VARCHAR(20)  NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    status           VARCHAR(20)  NOT NULL DEFAULT 'OPEN' CHECK (
        status IN ('OPEN', 'INVESTIGATING', 'ESCALATED', 'RESOLVED')
    ),
    occurrence_count INT          NOT NULL DEFAULT 1 CHECK (occurrence_count >= 1),
    source_trace_id  VARCHAR(128),
    assigned_to      UUID         REFERENCES app_users(id) ON DELETE SET NULL,
    opened_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    resolved_at      TIMESTAMPTZ,
    CONSTRAINT chk_incident_resolved_at CHECK (
        (status = 'RESOLVED' AND resolved_at IS NOT NULL) OR
        (status <> 'RESOLVED' AND resolved_at IS NULL)
    )
);

CREATE INDEX idx_incidents_active_service ON incidents (service_id, status)
    WHERE status <> 'RESOLVED';

-- Trigger para mantener updated_at en cualquier modificación
CREATE OR REPLACE FUNCTION set_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_incidents_updated_at
    BEFORE UPDATE ON incidents
    FOR EACH ROW
    EXECUTE FUNCTION set_updated_at();

-- 5. Registro de auditoría inmutable (quién cambió qué y cuándo)
CREATE TABLE audit_logs (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    incident_id   UUID         REFERENCES incidents(id) ON DELETE SET NULL,
    actor_user_id UUID         REFERENCES app_users(id) ON DELETE SET NULL,
    actor_name    VARCHAR(100) NOT NULL,
    action        VARCHAR(60)  NOT NULL,
    old_value     JSONB,
    new_value     JSONB,
    trace_id      VARCHAR(128),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_incident_created ON audit_logs (incident_id, created_at DESC);

-- 6. Vistas SQL para soporte y dashboards
CREATE OR REPLACE VIEW v_open_incidents_summary AS
SELECT
    s.code AS service_code,
    s.name AS service_name,
    i.severity,
    i.status,
    COUNT(i.id) AS total_incidents,
    MIN(i.opened_at) AS oldest_opened_at,
    ROUND(
        AVG(EXTRACT(EPOCH FROM (NOW() - i.opened_at)) / 60.0)::numeric,
        1
    ) AS avg_age_minutes
FROM incidents i
JOIN services s ON s.id = i.service_id
WHERE i.status <> 'RESOLVED'
GROUP BY s.code, s.name, i.severity, i.status
ORDER BY
    CASE i.severity
        WHEN 'CRITICAL' THEN 1
        WHEN 'HIGH' THEN 2
        WHEN 'MEDIUM' THEN 3
        WHEN 'LOW' THEN 4
        ELSE 5
    END,
    oldest_opened_at ASC;

CREATE OR REPLACE VIEW v_service_error_rate AS
SELECT
    s.code AS service_code,
    s.name AS service_name,
    COUNT(e.id) AS total_events_24h,
    COUNT(e.id) FILTER (
        WHERE e.event_type IN ('ERROR', 'TIMEOUT', 'INVALID_PAYLOAD')
           OR (e.http_status IS NOT NULL AND e.http_status >= 400)
    ) AS failed_events_24h,
    CASE
        WHEN COUNT(e.id) = 0 THEN 0.00
        ELSE ROUND(
            (
                COUNT(e.id) FILTER (
                    WHERE e.event_type IN ('ERROR', 'TIMEOUT', 'INVALID_PAYLOAD')
                       OR (e.http_status IS NOT NULL AND e.http_status >= 400)
                )::numeric * 100.0
            ) / COUNT(e.id),
            2
        )
    END AS error_rate_pct,
    ROUND(AVG(e.latency_ms)::numeric, 1) AS avg_latency_ms,
    MAX(e.occurred_at) AS last_event_at
FROM services s
LEFT JOIN integration_events e
    ON e.service_id = s.id
   AND e.occurred_at >= NOW() - INTERVAL '24 hours'
GROUP BY s.code, s.name
ORDER BY error_rate_pct DESC, total_events_24h DESC;
