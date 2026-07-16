-- The seed rows are stable identities used by the walkthrough, while their
-- prices come from environment-backed Flyway placeholders. This is repeatable
-- so changing a configured value updates an existing database on next startup.
UPDATE station.tariffs
SET price_per_kwh = ${tariff_5_price_per_kwh},
    start_fee = ${tariff_5_start_fee},
    currency = '${tariff_5_currency}'
WHERE id = 5;

UPDATE station.tariffs
SET price_per_kwh = ${tariff_6_price_per_kwh},
    start_fee = ${tariff_6_start_fee},
    currency = '${tariff_6_currency}'
WHERE id = 6;
