-- Display name fields for login accounts (self-service profile).

ALTER TABLE users
  ADD COLUMN first_name VARCHAR(64) NULL AFTER username,
  ADD COLUMN last_name VARCHAR(64) NULL AFTER first_name;
