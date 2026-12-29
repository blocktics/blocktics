-- ============================================================
-- V18: Ampliar session_token a text
-- Descripción: Los JWT RS256 (P0-05) superan los 255 caracteres de
-- VARCHAR(255) y el login fallaba con "value too long for type
-- character varying(255)". Se amplía la columna a TEXT.
-- Fecha: 2026-08-01
-- ============================================================

-- Up
ALTER TABLE user_sessions ALTER COLUMN session_token TYPE text;

-- Comentario de documentación
COMMENT ON COLUMN user_sessions.session_token IS 'JWT RS256 de sesión (access token); longitud variable, por eso TEXT';
