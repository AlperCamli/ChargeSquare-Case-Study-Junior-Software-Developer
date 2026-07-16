ALTER TABLE session.sessions
    ADD COLUMN connector_release_pending BOOLEAN NOT NULL DEFAULT false;
