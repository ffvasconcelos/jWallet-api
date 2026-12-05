--liquibase formatted sql
--changeset jwallet:004-idempotency-key-uuid
-- Existing keys must be valid UUIDs, unique regardless of hexadecimal letter case.
-- Conversion fails transactionally if legacy data is incompatible; no keys are discarded.
ALTER TABLE transfer_idempotency DROP CONSTRAINT ck_idempotency_key_format;
ALTER TABLE transfer_idempotency
    ALTER COLUMN idempotency_key TYPE UUID USING idempotency_key::uuid;
