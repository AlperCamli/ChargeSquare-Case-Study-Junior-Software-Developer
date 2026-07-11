-- Additive demo data for the panel's station list. The canonical seed
-- (station 1, tariffs 5/6, connectors 10/11) is untouched: tests and docs
-- depend on those exact rows.
INSERT INTO station.stations (id, name) VALUES
    (2, 'Ataşehir Depot');

-- Reuses tariffs 5 and 6: tariffs are shared price plans, not per-connector rows.
INSERT INTO station.connectors (id, station_id, tariff_id, type, power_kw, status) VALUES
    (12, 2, 5, 'CCS2-DC', 120.0, 'AVAILABLE'),
    (13, 2, 6, 'Type2-AC', 11.0, 'AVAILABLE');

SELECT setval(pg_get_serial_sequence('station.stations', 'id'), 2, true);
SELECT setval(pg_get_serial_sequence('station.connectors', 'id'), 13, true);
