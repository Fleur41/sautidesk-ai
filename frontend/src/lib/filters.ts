import { useSearchParams } from 'react-router'

/** Keep a list's filters in the address, so Back and shared links work. */
export function useFilters() {
  const [params, setParams] = useSearchParams()
  const change = (values: Record<string, string>) => {
    const step = 'page' in values || 'open' in values // Something Back should undo.
    setParams(
      (current) => {
        const next = new URLSearchParams(current)
        if (!step) next.delete('page')
        for (const [key, value] of Object.entries(values)) {
          if (value) next.set(key, value)
          else next.delete(key)
        }
        return next
      },
      { replace: !step },
    )
  }
  return { params, page: Math.max(1, Math.floor(Number(params.get('page'))) || 1), change }
}
