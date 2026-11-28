-- Self-service profile contact fields on login accounts.

ALTER TABLE users
  ADD COLUMN phone VARCHAR(32) NULL AFTER email,
  ADD COLUMN address_line1 VARCHAR(255) NULL AFTER phone,
  ADD COLUMN address_line2 VARCHAR(255) NULL AFTER address_line1,
  ADD COLUMN city VARCHAR(64) NULL AFTER address_line2,
  ADD COLUMN state VARCHAR(64) NULL AFTER city,
  ADD COLUMN postal_code VARCHAR(16) NULL AFTER state,
  ADD COLUMN country VARCHAR(64) NULL AFTER postal_code;
