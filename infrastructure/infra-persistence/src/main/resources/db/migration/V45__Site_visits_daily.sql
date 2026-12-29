-- ADR-0058: resumen diario de visitas a las páginas públicas (sin IPs, cookies ni identificadores).
CREATE TABLE site_visits_daily (
    instance_id UUID         NOT NULL,
    site_id     UUID         NOT NULL,
    day         DATE         NOT NULL,
    page        VARCHAR(200) NOT NULL,
    source      VARCHAR(20)  NOT NULL,
    device      VARCHAR(12)  NOT NULL,
    views       INTEGER      NOT NULL DEFAULT 0,
    visitors    INTEGER      NOT NULL DEFAULT 0,
    PRIMARY KEY (instance_id, site_id, day, page, source, device)
);

CREATE INDEX idx_site_visits_daily_instance_day ON site_visits_daily (instance_id, day);
