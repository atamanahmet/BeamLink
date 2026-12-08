ALTER TABLE file_transfer ADD COLUMN idle_minutes INTEGER NOT NULL DEFAULT 0;
ALTER TABLE file_transfer DROP COLUMN expires_at;
