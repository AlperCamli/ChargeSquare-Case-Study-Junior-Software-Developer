INSERT INTO session.users (id, name) VALUES
    (7, 'Demo Driver');

INSERT INTO session.wallets (user_id, balance, currency) VALUES
    (7, 500.00, 'TRY');

-- Explicit seed id bypasses the identity sequence; move it past 7.
SELECT setval(pg_get_serial_sequence('session.users', 'id'), 7, true);
-- Deliberate: the case study's walkthrough starts session ids at 100.
SELECT setval(pg_get_serial_sequence('session.sessions', 'id'), 99, true);
