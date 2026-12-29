-- V20__Standardize_timestamptz.sql
-- Estandarización de todas las columnas temporales a TIMESTAMPTZ (UTC)
-- Garantiza consistencia de zonas horarias en toda la plataforma y soporte multi-región.

DO $$
DECLARE
    rec RECORD;
BEGIN
    FOR rec IN
        SELECT table_name, column_name
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND data_type = 'timestamp without time zone'
          AND table_name NOT LIKE 'pg_%'
          AND table_name NOT LIKE 'flyway_%'
          AND table_name != 'blocktics_schema_history'
    LOOP
        EXECUTE format('ALTER TABLE %I ALTER COLUMN %I TYPE TIMESTAMPTZ USING %I AT TIME ZONE ''UTC''',
                       rec.table_name, rec.column_name, rec.column_name);
        RAISE NOTICE 'Columna %.% convertida a TIMESTAMPTZ', rec.table_name, rec.column_name;
    END LOOP;
END $$;
