// Client-side derivations over the already-fetched lists — same decision as
// the sessions table's Station column (see DESIGN.md: "derived, not stored").
// Display-only: nothing computed here feeds back into the API.

// totals[connectorId] = { energy, cost } summed over billed (COMPLETED)
// sessions; ACTIVE sessions have no cost/energy yet and contribute nothing.
export function totalsByConnector(sessions) {
  const totals = {}
  for (const s of sessions) {
    if (s.cost == null && s.energyKwh == null) continue
    const t = (totals[s.connectorId] ??= { energy: 0, cost: 0 })
    t.energy += Number(s.energyKwh ?? 0)
    t.cost += Number(s.cost ?? 0)
  }
  return totals
}

// Numeric comparator for [...rows].sort(...): unknown values (null) always
// sort last, in both directions.
export const numericSort = (valueOf, direction) => (a, b) => {
  const aValue = valueOf(a)
  const bValue = valueOf(b)
  if (aValue == null || bValue == null) return (aValue == null) - (bValue == null)
  return direction === 'asc' ? aValue - bValue : bValue - aValue
}
