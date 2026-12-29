-- Flyway Migration: V25__Update_default_user_passwords.sql
-- Establecer hashes BCrypt validos (strength 12) para los usuarios por defecto de desarrollo.
-- Solo aplica si el usuario no tiene contraseña asignada aún (password_hash IS NULL).
-- Contraseñas:
--   admin / superadmin: AdminSecure2024!
--   editor:             EditorSecure2024!
--   viewer:             ViewerSecure2024!

UPDATE users
SET password_hash = '$2a$12$4gSa/V5aewCvCU2Y.CVwUOETp9/87kW1Ja5P5mGMNSZeNbzHU9/d6',
    password_changed_at = NOW()
WHERE username IN ('admin', 'superadmin')
  AND password_hash IS NULL;

UPDATE users
SET password_hash = '$2a$12$X0rRRGIVD5ciZyoVxzKDKO9buc4q/twk.rlGEKb.ppbLVPZDVdJO2',
    password_changed_at = NOW()
WHERE username = 'editor'
  AND password_hash IS NULL;

UPDATE users
SET password_hash = '$2a$12$133wmYkebonMmuLVSgyIue43/faLSs22r9APMxEyjWvxUEFGVbXvW',
    password_changed_at = NOW()
WHERE username = 'viewer'
  AND password_hash IS NULL;
