import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { PhoneOff } from 'lucide-react'
import { Card, EmptyState, ErrorState, inputStyle, Loading, PageHeader, Pagination, SearchBox } from '../../components/ui'
import { api } from '../../lib/api'
import { useFilters } from '../../lib/filters'
import { LANGUAGES } from '../../lib/format'
import type { Call, Page } from '../../lib/types'
import { CallRow, STATUS_LABELS } from './CallRow'

/** What the dashboard counts as answered and missed, so that its figures can open the calls behind them. */
const GROUPS: Record<string, { label: string; statuses: string[] }> = {
  answered: { label: 'All answered', statuses: ['in_progress', 'completed', 'escalated'] },
  unanswered: { label: 'Missed or dropped', statuses: ['missed', 'failed'] },
}

export default function CallHistoryPage() {
  const { params, page, change } = useFilters()
  const filters = {
    q: params.get('q') ?? '',
    status: params.get('status') ?? '',
    language: params.get('language') ?? '',
  }

  const { data, isPending, isError, error, refetch, isPlaceholderData } = useQuery({
    queryKey: ['calls', filters, page],
    queryFn: () => api.get<Page<Call>>('/calls', { ...filters, status: GROUPS[filters.status]?.statuses ?? filters.status, page }),
    placeholderData: keepPreviousData,
  })
  const filtered = Object.values(filters).some(Boolean)

  return (
    <>
      <PageHeader title="Call History" subtitle="Every call, with its summary and transcript." />
      <Card>
        <div role="search" className="mb-4 grid gap-3 sm:grid-cols-[1fr_auto_auto]">
          <SearchBox label="Search by name, number or summary" value={filters.q} onChange={(q) => change({ q })} />
          <select aria-label="Status" className={inputStyle} value={filters.status} onChange={(event) => change({ status: event.target.value })}>
            <option value="">Any status</option>
            {Object.entries(GROUPS).map(([value, { label }]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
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
