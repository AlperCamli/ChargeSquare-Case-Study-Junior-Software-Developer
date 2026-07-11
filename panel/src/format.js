// Display-only formatting. All money math happens in the backend (BigDecimal);
// the panel never computes with these numbers.
export function money(value) {
  return Number(value).toFixed(2)
}

export function tariffLine(tariff) {
  return `${money(tariff.pricePerKwh)}/kWh + ${money(tariff.startFee)} start (${tariff.currency})`
}

export function timestamp(isoInstant) {
  return isoInstant ? new Date(isoInstant).toLocaleString() : '—'
}
