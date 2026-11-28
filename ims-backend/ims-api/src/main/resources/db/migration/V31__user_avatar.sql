-- Login-account profile photo (self-service avatar).

ALTER TABLE users
  ADD COLUMN avatar_url VARCHAR(1024) NULL AFTER country;
