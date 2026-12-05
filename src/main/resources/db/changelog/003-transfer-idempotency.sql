--liquibase formatted sql
--changeset jwallet:003-transfer-idempotency
CREATE TABLE transfer_idempotency (
    idempotency_key VARCHAR(128) PRIMARY KEY,
    source_wallet_id UUID NOT NULL,
    target_wallet_id UUID NOT NULL,
    amount NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    transfer_id UUID UNIQUE REFERENCES transfers(id),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_idempotency_key_format CHECK (idempotency_key ~ '^[!-~]{1,128}$'),
    CONSTRAINT ck_idempotency_different_wallets CHECK (source_wallet_id <> target_wallet_id)
);
