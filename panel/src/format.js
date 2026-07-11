// Display-only formatting. All billing math happens in the backend
// (BigDecimal); the panel only sums already-billed figures for display
// (derive.js), never computes a price.
export function money(value) {
  return Number(value).toFixed(2)
}

// kWh figures carry up to 3 decimals; trim the float noise a client-side sum
// can pick up (18.500000000000004 → "18.5").
export function energy(value) {
  return String(Number(Number(value).toFixed(3)))
}

export function tariffLine(tariff) {
  return `${money(tariff.pricePerKwh)}/kWh + ${money(tariff.startFee)} start (${tariff.currency})`
}

export function timestamp(isoInstant) {
  return isoInstant ? new Date(isoInstant).toLocaleString() : '—'
}
