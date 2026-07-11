import { useCallback, useState } from 'react'
import { useAuth } from './AuthContext'
import { useLoad } from './useLoad'
import { money } from './format'

export default function UsersScreen({ onOpenUserSessions }) {
  const { api, auth } = useAuth()
  const fetchUsers = useCallback(() => api.listUsers(), [api])
  const { data: users, error, loading, reload } = useLoad(fetchUsers)

  const [search, setSearch] = useState('')
  const [balanceFilter, setBalanceFilter] = useState('ALL')
  const [sort, setSort] = useState('id')

  // Confirmation of the last top-up; lives at screen level so it survives the
  // table reload that refreshes the balances.
  const [topUp, setTopUp] = useState(null)

  // Client-side filter/sort: the whole list is already fetched (see DESIGN.md).
  let visible = users ?? []
  if (search.trim()) {
    const needle = search.trim().toLowerCase()
    visible = visible.filter((u) => u.name.toLowerCase().includes(needle))
  }
  if (balanceFilter === 'NEGATIVE') visible = visible.filter((u) => Number(u.balance) < 0)
  if (sort === 'name') visible = [...visible].sort((a, b) => a.name.localeCompare(b.name))
  if (sort === 'balance-asc') visible = [...visible].sort((a, b) => Number(a.balance) - Number(b.balance))
  if (sort === 'balance-desc') visible = [...visible].sort((a, b) => Number(b.balance) - Number(a.balance))

  return (
    <section>
      <div className="section-head">
        <h2>Users</h2>
        <button onClick={reload} disabled={loading}>Refresh</button>
      </div>

      <div className="toolbar">
        <label>
          search name
          <input value={search} onChange={(e) => setSearch(e.target.value)} />
        </label>
        <label>
          balance
          <select value={balanceFilter} onChange={(e) => setBalanceFilter(e.target.value)}>
            <option value="ALL">All</option>
            <option value="NEGATIVE">In debt (&lt; 0)</option>
          </select>
        </label>
        <label>
          sort by
          <select value={sort} onChange={(e) => setSort(e.target.value)}>
            <option value="id">ID</option>
            <option value="name">Name</option>
            <option value="balance-asc">Balance low→high</option>
            <option value="balance-desc">Balance high→low</option>
          </select>
        </label>
      </div>

      {topUp && (
        <div className="receipt-box">
          Wallet for user {topUp.userId} topped up — new balance {money(topUp.balance)}.
        </div>
      )}

      {loading && <p className="loading">Loading…</p>}
      {error && <div className="error-banner">{error}</div>}
      {users && !loading && !error && (
        visible.length === 0 ? (
          <p className="empty">{users.length === 0 ? 'No users.' : 'No users match.'}</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>User</th>
                <th>Name</th>
                <th className="num">Balance</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {visible.map((u) => (
                <tr key={u.userId} className="clickable" onClick={() => onOpenUserSessions(u.userId)}>
                  <td>{u.userId}</td>
                  <td>{u.name}</td>
                  <td className={Number(u.balance) < 0 ? 'num negative' : 'num'}>
                    {money(u.balance)} {u.currency}
                  </td>
                  {/* stopPropagation: interacting with the top-up form must not
                      trigger the row's navigation to the user's sessions */}
                  <td onClick={(e) => e.stopPropagation()}>
                    <AddBalanceAction
                      userId={u.userId}
                      isAdmin={auth.role === 'ADMIN'}
                      api={api}
                      onToppedUp={(result) => {
                        setTopUp(result)
                        reload()
                      }}
                    />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )
      )}
      <p className="hint">
        Click a user to see their session history. A negative balance blocks new starts until topped up.
      </p>
    </section>
  )
}

// Inline per-row wallet top-up — the recovery when a start is blocked with
// 409 INSUFFICIENT_BALANCE, sitting next to the balance it changes.
function AddBalanceAction({ userId, isAdmin, api, onToppedUp }) {
  const [open, setOpen] = useState(false)
  const [amount, setAmount] = useState('')
  const [topUpError, setTopUpError] = useState(null)
  const [submitting, setSubmitting] = useState(false)

  // Same visible-but-disabled pattern as start/stop: shows the gating is
  // deliberate, and the backend enforces the ADMIN rule regardless.
  if (!isAdmin) {
    return <button disabled title="Requires ADMIN role">Add balance</button>
  }

  if (!open) {
    return <button onClick={() => setOpen(true)}>Add balance</button>
  }

  async function handleTopUp(event) {
    event.preventDefault()
    setSubmitting(true)
    setTopUpError(null)
    try {
      const result = await api.topUpWallet(userId, Number(amount))
      setOpen(false)
      setAmount('')
      onToppedUp(result)
    } catch (err) {
      // e.g. 400 VALIDATION_ERROR for a bad amount
      setTopUpError(err.message)
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <form className="start-form" onSubmit={handleTopUp}>
      <label>
        amount
        <input
          type="number"
          min="0.01"
          step="0.01"
          value={amount}
          onChange={(e) => setAmount(e.target.value)}
          required
        />
      </label>
      <button type="submit" disabled={submitting}>
        {submitting ? 'Adding…' : 'Add'}
      </button>
      {topUpError && <div className="error-banner">{topUpError}</div>}
    </form>
  )
}
