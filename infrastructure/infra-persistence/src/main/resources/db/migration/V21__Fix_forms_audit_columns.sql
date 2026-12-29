-- V21: Agregar columnas de auditoría de BaseEntity a tablas forms
ALTER TABLE forms_forms ADD COLUMN IF NOT EXISTS updated_by UUID;
ALTER TABLE forms_submissions ADD COLUMN IF NOT EXISTS created_by UUID;
ALTER TABLE forms_submissions ADD COLUMN IF NOT EXISTS updated_by UUID;
