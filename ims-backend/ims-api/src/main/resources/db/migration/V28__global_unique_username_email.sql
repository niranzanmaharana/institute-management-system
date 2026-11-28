-- Global unique username/email so login can resolve tenant without institute code.

-- Rename colliding demo admins to match UI defaults before adding global unique keys.
UPDATE users u
INNER JOIN institutes i ON i.id = u.institute_id
SET u.username = CASE
  WHEN i.code = 'DEMO_A' AND u.username = 'admin' THEN 'admin-a'
  WHEN i.code = 'DEMO_B' AND u.username = 'admin' THEN 'admin-b'
  ELSE CONCAT(u.username, '-', LOWER(REPLACE(i.code, '_', '-')))
END
WHERE u.username IN (
  SELECT username FROM (
    SELECT username FROM users GROUP BY username HAVING COUNT(*) > 1
  ) dup
);

UPDATE users u
INNER JOIN institutes i ON i.id = u.institute_id
SET u.email = CONCAT(
  SUBSTRING_INDEX(u.email, '@', 1),
  '+',
  LOWER(REPLACE(i.code, '_', '-')),
  '@',
  SUBSTRING_INDEX(u.email, '@', -1)
)
WHERE u.email IN (
  SELECT email FROM (
    SELECT email FROM users GROUP BY email HAVING COUNT(*) > 1
  ) dup
);

ALTER TABLE users DROP INDEX uk_users_institute_username;
ALTER TABLE users DROP INDEX uk_users_institute_email;
ALTER TABLE users ADD UNIQUE KEY uk_users_username (username);
ALTER TABLE users ADD UNIQUE KEY uk_users_email (email);
