-- Flyway Migration: V9__Envers_revinfo_table.sql
-- Tabla de revisión para Hibernate Envers

CREATE TABLE IF NOT EXISTS revinfo (
    rev INTEGER NOT NULL PRIMARY KEY,
    revtstmp BIGINT,
    user_id UUID,
    instance_id UUID,
    ip_address VARCHAR(45),
    user_agent TEXT,
    request_id VARCHAR(255)
);

CREATE INDEX idx_revinfo_user ON revinfo(user_id);
CREATE INDEX idx_revinfo_instance ON revinfo(instance_id);
CREATE INDEX idx_revinfo_timestamp ON revinfo(revtstmp);

