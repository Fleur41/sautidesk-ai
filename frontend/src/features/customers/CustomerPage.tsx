import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { ArrowLeft, CalendarPlus, Pencil } from 'lucide-react'
import { type ReactNode, useState } from 'react'
import { Link, useParams } from 'react-router'
import { Button, buttonStyle, Card, ErrorState, Loading, PageHeader, Pagination } from '../../components/ui'
import { api } from '../../lib/api'
import { customerName, dateTime, LANGUAGES } from '../../lib/format'
import { useBusiness } from '../../lib/queries'
import type { Appointment, Call, CustomerProfile, Page } from '../../lib/types'
import { AppointmentRow } from '../appointments/AppointmentRow'
import { CallRow } from '../calls/CallRow'
import { CustomerDialog } from './CustomerForm'

const PAGE_SIZE = 5

/** One paged list of what this customer did. `name` is both the API path and the cache key. */
function History<T extends { id: string }>({
  name,
  title,
  empty,
  customerId,
  sort,
  children,
}: {
  name: 'appointments' | 'calls'
  title: string
  empty: string
  customerId: string
  sort?: string
  children: (item: T) => ReactNode
}) {
  const [page, setPage] = useState(1)
  const { data, isPending, isError, error, refetch } = useQuery({
    queryKey: [name, 'customer', customerId, page],
    queryFn: () => api.get<Page<T>>(`/${name}`, { customer_id: customerId, page, page_size: PAGE_SIZE, sort }),
    placeholderData: keepPreviousData,
  })
  return (
    <Card>
      <h2 className="mb-1 text-lg font-semibold">{title}</h2>
      {isPending ? (
        <Loading />
      ) : isError ? (
        <ErrorState error={error} retry={refetch} />
      ) : data.total === 0 ? (
        <p className="py-6 text-center text-sm text-muted">{empty}</p>
      ) : (
        <>
          <ul className="divide-y divide-line">{data.items.map(children)}</ul>
          {data.total > PAGE_SIZE && <Pagination page={page} pageSize={PAGE_SIZE} total={data.total} onChange={setPage} />}
        </>
      )}
    </Card>
  )
}

export default function CustomerPage() {
  const { id = '' } = useParams()
  const [editing, setEditing] = useState(false)
  const { data: business } = useBusiness()
  const { data: customer, isPending, isError, error, refetch } = useQuery({
    queryKey: ['customers', 'one', id],
    queryFn: () => api.get<CustomerProfile>(`/customers/${encodeURIComponent(id)}`),
  })
  if (isPending) return <Loading />
  if (isError) return <ErrorState error={error} retry={refetch} />

  const facts = [
    ['Phone', <a href={`tel:${customer.phone}`} className="text-brand">{customer.phone}</a>],
    ['Email', customer.email ? <a href={`mailto:${customer.email}`} className="text-brand">{customer.email}</a> : 'Not given'],
    ['Language', LANGUAGES[customer.language]],
    ['Calls', customer.total_calls],
    ['Last call', customer.last_call_at ? dateTime(customer.last_call_at, business?.timezone) : 'Never'],
    ['Customer since', dateTime(customer.created_at, business?.timezone)],
  ] as const
  return (
    <>
      <Link to="/customers" className="mb-4 inline-flex items-center gap-1.5 text-sm font-semibold text-brand">
        <ArrowLeft className="size-4" aria-hidden /> Customers
      </Link>
      <PageHeader title={customerName(customer)} subtitle="Profile and contact history.">
        <div className="flex flex-wrap gap-2">
          <Button kind="secondary" onClick={() => setEditing(true)}>
            <Pencil className="size-4" aria-hidden /> Edit
          </Button>
          <Link to={`/appointments?open=new&customer=${customer.id}`} className={buttonStyle()}>
            <CalendarPlus className="size-4" aria-hidden /> Book appointment
          </Link>
        </div>
      </PageHeader>
      <div className="grid items-start gap-4 lg:grid-cols-[20rem_1fr]">
        <Card>
          <dl className="space-y-3 text-sm">
            {facts.map(([label, value]) => (
              <div key={label}>
                <dt className="text-muted">{label}</dt>
                <dd className="font-medium break-words">{value}</dd>
              </div>
            ))}
          </dl>
          {customer.notes && (
            <div className="mt-4 border-t border-line pt-4 text-sm">
              <h2 className="text-muted">Notes</h2>
              <p className="break-words whitespace-pre-wrap">{customer.notes}</p>
            </div>
          )}
        </Card>
        <div className="space-y-4">
          <History<Appointment> key={`a${id}`} name="appointments" title="Appointments" empty="No appointments yet." customerId={id} sort="-starts_at">
            {(item) => <AppointmentRow key={item.id} appointment={item} to={`/appointments?open=${item.id}`} />}
          </History>
          <History<Call> key={`c${id}`} name="calls" title="Calls" empty="No calls yet." customerId={id}>
            {(item) => <CallRow key={item.id} call={item} />}
          </History>
        </div>
      </div>
      {editing && <CustomerDialog customer={customer} onClose={() => setEditing(false)} onSaved={() => setEditing(false)} />}
    </>
  )
}
