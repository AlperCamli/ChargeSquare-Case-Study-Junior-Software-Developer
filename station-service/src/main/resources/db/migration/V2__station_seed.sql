INSERT INTO station.stations (id, name) VALUES
    (1, 'Kadıköy Hub');

INSERT INTO station.tariffs (id, price_per_kwh, start_fee, currency) VALUES
    (5, 8.50, 2.00, 'TRY'),
    (6, 5.75, 0.00, 'TRY');

INSERT INTO station.connectors (id, station_id, tariff_id, type, power_kw, status) VALUES
    (10, 1, 5, 'CCS2-DC', 60.0, 'AVAILABLE'),
    (11, 1, 6, 'Type2-AC', 22.0, 'AVAILABLE');

-- Explicit seed ids bypass the identity sequences; move each sequence past the
-- highest seeded id so future inserts do not collide.
SELECT setval(pg_get_serial_sequence('station.stations', 'id'), 1, true);
SELECT setval(pg_get_serial_sequence('station.tariffs', 'id'), 6, true);
SELECT setval(pg_get_serial_sequence('station.connectors', 'id'), 11, true);
