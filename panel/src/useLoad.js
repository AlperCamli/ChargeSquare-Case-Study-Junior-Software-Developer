import { useCallback, useEffect, useState } from 'react'

// Every read screen needs the same trio — loading indicator, error banner,
// refresh — so the pattern lives here once. `fetcher` must be referentially
// stable (wrap it in useCallback at the call site) or every render refetches.
export function useLoad(fetcher) {
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const [loading, setLoading] = useState(true)

  const reload = useCallback(() => {
    setLoading(true)
    setError(null)
    fetcher()
      .then(setData)
      .catch((err) => setError(err.message))
      .finally(() => setLoading(false))
  }, [fetcher])

  useEffect(() => {
    reload()
  }, [reload])

  return { data, error, loading, reload }
}
