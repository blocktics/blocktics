-- V14__Fix_components_version_columns.sql
-- Align components table with BaseEntity @Version (BIGINT) mapping.
-- The original `version VARCHAR(50)` held the software version string;
-- rename it to `component_version` and add a proper `version BIGINT` for
-- optimistic locking. Drop `version_number` (superseded).

ALTER TABLE components
    RENAME COLUMN version TO component_version;

ALTER TABLE components
    DROP COLUMN IF EXISTS version_number;

ALTER TABLE components
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
