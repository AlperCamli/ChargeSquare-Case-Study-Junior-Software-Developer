ALTER TABLE session.sessions
    -- wallet_balance_after is stored at settlement so an idempotent replay can
    -- return the ORIGINAL receipt verbatim, without re-reading a wallet that
    -- may have moved since
    ADD COLUMN idempotency_key      TEXT NULL,
    ADD COLUMN wallet_balance_after NUMERIC(10,2) NULL;

-- partial index: only sessions stopped with a key participate in uniqueness
CREATE UNIQUE INDEX sessions_idempotency_key_uq
    ON session.sessions (idempotency_key)
    WHERE idempotency_key IS NOT NULL;
