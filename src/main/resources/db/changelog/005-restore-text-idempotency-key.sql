--liquibase formatted sql
--changeset jwallet:005-restore-text-idempotency-key
-- Revert the UUID-only requirement without deleting existing reservations.
ALTER TABLE transfer_idempotency
    ALTER COLUMN idempotency_key TYPE VARCHAR(128) USING idempotency_key::text;
ALTER TABLE transfer_idempotency
    ADD CONSTRAINT ck_idempotency_key_format
        CHECK (idempotency_key ~ '^[!-~]{1,128}$');
