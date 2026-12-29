-- Script de inicialización de PostgreSQL
-- Este script se ejecuta automáticamente al iniciar el contenedor por primera vez

-- Crear extensiones necesarias
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- Configuraciones recomendadas
ALTER SYSTEM SET shared_preload_libraries = 'pg_stat_statements';
ALTER SYSTEM SET log_statement = 'all';
ALTER SYSTEM SET log_min_duration_statement = 1000;

-- Nota: Las tablas se crean mediante Flyway migrations
-- Este script solo configura la base de datos inicial

