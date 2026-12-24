-- =============================================
-- V030: device_tokens.token_digest
--
-- Access tokens are 256-bit random values. token_digest holds the SHA-256 of the token in hex, so a
-- token is found with one indexed lookup. Tokens issued from this version on carry only the digest;
-- token_hash becomes nullable for them. A token issued earlier has token_hash only: its digest is
-- filled in the first time it is presented.
-- =============================================

ALTER TABLE device_tokens ADD COLUMN token_digest VARCHAR(64);
ALTER TABLE device_tokens ALTER COLUMN token_hash DROP NOT NULL;
ALTER TABLE device_tokens ADD CONSTRAINT uk_device_tokens_digest UNIQUE (token_digest);
ALTER TABLE device_tokens ADD CONSTRAINT ck_device_tokens_secret
    CHECK (token_hash IS NOT NULL OR token_digest IS NOT NULL);
