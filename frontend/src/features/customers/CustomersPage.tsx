import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Plus, User, Users } from 'lucide-react'
import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { Avatar, Button, Card, EmptyState, ErrorState, inputStyle, Loading, PageHeader, Pagination, SearchBox } from '../../components/ui'
import { api } from '../../lib/api'
import { useFilters } from '../../lib/filters'
import { timeAgo } from '../../lib/format'
import type { CustomerProfile, Page } from '../../lib/types'
import { CustomerDialog } from './CustomerForm'

export default function CustomersPage() {
  const { params, page, change } = useFilters()
  const navigate = useNavigate()
  const [adding, setAdding] = useState(false)
  const q = params.get('q') ?? ''
  const sort = params.get('sort') === 'newest' ? '-created_at' : 'name'
  const { data, isPending, isError, error, refetch, isPlaceholderData } = useQuery({
    queryKey: ['customers', 'list', q, sort, page],
    queryFn: () => api.get<Page<CustomerProfile>>('/customers', { q, sort, page }),
    placeholderData: keepPreviousData,
  })

  return (
    <>
      <PageHeader title="Customers" subtitle="Everyone who has called or booked.">
        <Button onClick={() => setAdding(true)}>
          <Plus className="size-4" aria-hidden /> Add customer
        </Button>
      </PageHeader>
      <Card>
        <div role="search" className="mb-4 grid gap-3 sm:grid-cols-[1fr_auto]">
          <SearchBox label="Search by name, phone or email" value={q} onChange={(next) => change({ q: next })} />
          <select
            aria-label="Sort"
            className={inputStyle}
            value={sort === 'name' ? '' : 'newest'}
            onChange={(event) => change({ sort: event.target.value })}
          >
            <option value="">Name, A to Z</option>
            <option value="newest">Newest first</option>
          </select>
        </div>
        {isPending ? (
          <Loading />
        ) : isError ? (
          <ErrorState error={error} retry={refetch} />
        ) : data.total === 0 ? (
          <EmptyState icon={Users} title={q ? 'No customers match' : 'No customers yet'}>
            {q ? 'Try a different search.' : 'New callers are added by themselves. You can also add someone yourself.'}
          </EmptyState>
        ) : (
          <div className={isPlaceholderData ? 'opacity-60' : ''}>
            <table className="mb-4 w-full text-left text-sm">
              <thead className="border-b border-line text-xs text-muted">
                <tr>
                  <th className="py-2 pr-3 font-semibold">Name</th>
                  <th className="hidden py-2 pr-3 font-semibold sm:table-cell">Phone</th>
                  <th className="hidden py-2 pr-3 font-semibold lg:table-cell">Email</th>
                  <th className="py-2 pr-3 text-right font-semibold">Calls</th>
                  <th className="py-2 text-right font-semibold">Last call</th>
                  <td className="hidden sm:table-cell" />
                </tr>
              </thead>
              <tbody className="divide-y divide-line">
                {data.items.map((customer) => (
                  <tr key={customer.id} className="relative hover:bg-canvas">
                    <td className="py-3 pr-3">
                      {/* The link covers the row, so all of it can be clicked. */}
                      <span className="flex items-center gap-3">
                        <Avatar name={customer.name} icon={User} />
                        <span>
                          <Link to={`/customers/${customer.id}`} className="text-base font-semibold after:absolute after:inset-0">
                            {customer.name || 'Unknown name'}
                          </Link>
                          <span className="block text-muted sm:hidden">{customer.phone}</span>
                        </span>
                      </span>
                    </td>
                    <td className="hidden py-3 pr-3 whitespace-nowrap sm:table-cell">{customer.phone}</td>
                    <td className="hidden max-w-60 truncate py-3 pr-3 lg:table-cell">{customer.email ?? '–'}</td>
                    <td className="py-3 pr-3 text-right tabular-nums">{customer.total_calls}</td>
                    <td className="py-3 text-right whitespace-nowrap text-muted">
                      {customer.last_call_at ? timeAgo(customer.last_call_at) : 'Never'}
                    </td>
                    <td className="hidden w-20 py-3 text-right sm:table-cell" aria-hidden>
                      <span className="rounded-full border border-line bg-white px-4 py-1.5 font-semibold text-brand">View</span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            <Pagination page={page} pageSize={data.page_size} total={data.total} onChange={(next) => change({ page: String(next) })} />
          </div>
        )}
      </Card>
      {adding && <CustomerDialog onClose={() => setAdding(false)} onSaved={(id) => navigate(`/customers/${id}`)} />}
    </>
  )
}
