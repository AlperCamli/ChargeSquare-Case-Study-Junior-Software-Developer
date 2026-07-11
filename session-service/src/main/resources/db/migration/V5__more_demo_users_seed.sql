-- Additive demo data for the panel's Users tab. The canonical seed
-- (user 7 'Demo Driver', wallet 500.00 TRY) is untouched: tests and docs
-- depend on those exact rows.
INSERT INTO session.users (id, name) VALUES
    (8, 'Ayşe Yılmaz'),
    (9, 'Mehmet Kaya');

-- User 9 is seeded in debt on purpose: it demos the panel's negative-balance
-- filter and the 409 INSUFFICIENT_BALANCE start block + top-up recovery.
INSERT INTO session.wallets (user_id, balance, currency) VALUES
    (8, 250.00, 'TRY'),
    (9, -75.50, 'TRY');

SELECT setval(pg_get_serial_sequence('session.users', 'id'), 9, true);
