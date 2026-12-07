-- Familia de refresh tokens: permite revocar toda la cadena si se reutiliza un token rotado.
ALTER TABLE vtt.refresh_tokens ADD COLUMN family_id UUID;
UPDATE vtt.refresh_tokens SET family_id = id WHERE family_id IS NULL;
ALTER TABLE vtt.refresh_tokens ALTER COLUMN family_id SET NOT NULL;
CREATE INDEX idx_refresh_family ON vtt.refresh_tokens(family_id);
