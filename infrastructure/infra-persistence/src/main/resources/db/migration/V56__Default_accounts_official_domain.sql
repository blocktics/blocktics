-- Las cuentas sembradas usan el dominio oficial, blocktics.org. No cambia los correos que alguien haya editado.
UPDATE users u
SET email = u.username || '@blocktics.org'
WHERE u.username IN ('superadmin', 'admin', 'guest', 'editor', 'viewer')
  AND u.email = u.username || '@blocktics.com'
  AND NOT EXISTS (SELECT 1 FROM users o WHERE o.email = u.username || '@blocktics.org');
