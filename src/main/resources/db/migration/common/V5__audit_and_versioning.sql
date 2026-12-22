-- Concorrência otimista (@Version) e auditoria (quando foi criado / alterado pela última vez)
ALTER TABLE laboratories ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE laboratories ADD COLUMN created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE laboratories ADD COLUMN updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE reservations ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE reservations ADD COLUMN updated_at TIMESTAMP;
UPDATE reservations SET updated_at = COALESCE(cancelled_at, created_at);
ALTER TABLE reservations ALTER COLUMN updated_at SET NOT NULL;
