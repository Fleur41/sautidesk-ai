import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { PhoneOff, Search } from 'lucide-react'
import { useEffect, useState } from 'react'
import { useSearchParams } from 'react-router'
import { Card, EmptyState, ErrorState, inputStyle, Loading, PageHeader, Pagination } from '../../components/ui'
import { api } from '../../lib/api'
import { LANGUAGES } from '../../lib/format'
import type { Call, Page } from '../../lib/types'
import { CallRow, STATUS_LABELS } from './CallRow'

export default function CallHistoryPage() {
  // The filters live in the address, so Back and shared links keep them.
  const [params, setParams] = useSearchParams()
  const filters = {
    q: params.get('q') ?? '',
    status: params.get('status') ?? '',
    language: params.get('language') ?? '',
  }
  const page = Math.max(1, Number(params.get('page')) || 1)
  const change = (values: Record<string, string>) =>
    setParams(
      (current) => {
        const next = new URLSearchParams(current)
        next.delete('page')
        for (const [key, value] of Object.entries(values)) {
          if (value) next.set(key, value)
          else next.delete(key)
        }
        return next
      },
      { replace: !('page' in values) },
    )

  const [typed, setTyped] = useState(filters.q)
  useEffect(() => setTyped(filters.q), [filters.q])
  useEffect(() => {
    if (typed === filters.q) return
    const timer = setTimeout(() => change({ q: typed }), 300)
    return () => clearTimeout(timer)
  })

  const { data, isPending, isError, error, refetch, isPlaceholderData } = useQuery({
    queryKey: ['calls', filters, page],
    queryFn: () => api.get<Page<Call>>('/calls', { ...filters, page }),
    placeholderData: keepPreviousData,
  })
  const filtered = Object.values(filters).some(Boolean)

  return (
    <>
      <PageHeader title="Call History" subtitle="Every call, with its summary and transcript." />
      <Card>
        <div role="search" className="mb-4 grid gap-3 sm:grid-cols-[1fr_auto_auto]">
          <label className="relative">
            <span className="sr-only">Search by name, number or summary</span>
            <Search className="absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted" aria-hidden />
            <input
              type="search"
              className={`${inputStyle} pl-9`}
              placeholder="Search by name, number or summary"
              maxLength={100}
              value={typed}
              onChange={(event) => setTyped(event.target.value)}
            />
          </label>
          <select aria-label="Status" className={inputStyle} value={filters.status} onChange={(event) => change({ status: event.target.value })}>
            <option value="">Any status</option>
            {Object.entries(STATUS_LABELS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
          <select aria-label="Language" className={inputStyle} value={filters.language} onChange={(event) => change({ language: event.target.value })}>
            <option value="">Any language</option>
            {Object.entries(LANGUAGES).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </div>
        {isPending ? (
          <Loading />
        ) : isError ? (
          <ErrorState error={error} retry={refetch} />
        ) : data.total === 0 ? (
          <EmptyState icon={PhoneOff} title={filtered ? 'No calls match' : 'No calls yet'}>
            {filtered ? 'Try a different search or filter.' : 'Calls appear here once people start calling.'}
          </EmptyState>
        ) : (
          <div className={isPlaceholderData ? 'opacity-60' : ''}>
            <ul className="divide-y divide-line pb-4">
              {data.items.map((call) => (
                <CallRow key={call.id} call={call} />
              ))}
            </ul>
            <Pagination page={page} pageSize={data.page_size} total={data.total} onChange={(next) => change({ page: String(next) })} />
          </div>
        )}
      </Card>
    </>
  )
}
