import { useQuery } from '@tanstack/react-query'
import { Phone, Search, Users } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link, useSearchParams } from 'react-router'
import { Card, EmptyState, ErrorState, Loading, PageHeader } from '../../components/ui'
import { api } from '../../lib/api'
import type { Call, CustomerProfile, Page } from '../../lib/types'
import { CallRow } from '../calls/CallRow'

const SHOWN = 5

function Results<T>({ title, path, icon, q, row }: { title: string; path: 'customers' | 'calls'; icon: typeof Users; q: string; row: (item: T) => ReactNode }) {
  const { data, isPending, isError, error, refetch } = useQuery({
    queryKey: [path, 'search', q],
    queryFn: () => api.get<Page<T>>(`/${path}`, { q, page_size: SHOWN }),
  })
  return (
    <Card>
      <div className="flex items-center justify-between gap-3">
        <h2 className="text-lg font-semibold">{title}</h2>
        {data && data.total > SHOWN && (
          <Link to={`/${path}?${new URLSearchParams({ q })}`} className="text-sm font-semibold text-brand">
            See all {data.total}
          </Link>
        )}
      </div>
      {isPending ? (
        <Loading />
      ) : isError ? (
        <ErrorState error={error} retry={refetch} />
      ) : data.items.length ? (
        <ul className="divide-y divide-line">{data.items.map(row)}</ul>
      ) : (
        <EmptyState icon={icon} title={`No ${path} match`} />
      )}
    </Card>
  )
}

export default function SearchPage() {
  const q = (useSearchParams()[0].get('q') ?? '').trim().slice(0, 100)
  return (
    <>
      <PageHeader title="Search" subtitle={q ? `Results for “${q}”` : 'Find customers and calls.'} />
      {q ? (
        <div className="grid grid-cols-1 items-start gap-4 lg:grid-cols-2">
          <Results<CustomerProfile>
            title="Customers"
            path="customers"
            icon={Users}
            q={q}
            row={(customer) => (
              <li key={customer.id}>
                <Link to={`/customers/${customer.id}`} className="-mx-2 block rounded-lg px-2 py-3 text-sm hover:bg-canvas">
                  <span className="block font-semibold">{customer.name || 'Unknown name'}</span>
                  <span className="block text-muted">{[customer.phone, customer.email].filter(Boolean).join(' · ')}</span>
                </Link>
              </li>
            )}
          />
          <Results<Call> title="Calls" path="calls" icon={Phone} q={q} row={(call) => <CallRow key={call.id} call={call} />} />
        </div>
      ) : (
        <Card>
          <EmptyState icon={Search} title="What are you looking for?">
            Type a name, a phone number or something from a call summary in the box at the top.
          </EmptyState>
        </Card>
      )}
    </>
  )
}
