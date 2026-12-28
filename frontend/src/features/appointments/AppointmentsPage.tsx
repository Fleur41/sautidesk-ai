import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { CalendarDays, Plus } from 'lucide-react'
import { Button, Card, EmptyState, ErrorState, Loading, PageHeader, Pagination } from '../../components/ui'
import { api } from '../../lib/api'
import { addDays, dayName, startOfDay } from '../../lib/days'
import { useFilters } from '../../lib/filters'
import { useBusiness } from '../../lib/queries'
import type { Appointment, Business, Page } from '../../lib/types'
import { AppointmentDialog, NewAppointmentDialog } from './AppointmentDialog'
import { AppointmentRow } from './AppointmentRow'
import { Calendar } from './Calendar'

const TABS = {
  upcoming: { label: 'Upcoming', empty: 'No upcoming appointments' },
  past: { label: 'Past', empty: 'No past appointments' },
  cancelled: { label: 'Cancelled', empty: 'No cancelled appointments' },
}
type Tab = keyof typeof TABS

function listFilter(tab: Tab, day: string, timeZone: string) {
  if (day) return { starts_from: startOfDay(day, timeZone), starts_before: startOfDay(addDays(day, 1), timeZone) }
  const now = new Date().toISOString()
  if (tab === 'upcoming') return { starts_from: now, status: ['pending', 'confirmed'] }
  if (tab === 'past') return { starts_before: now, status: ['pending', 'confirmed', 'completed', 'no_show'], sort: '-starts_at' }
  return { status: ['cancelled'], sort: '-starts_at' }
}

function Appointments({ business }: { business: Business }) {
  const { params, page, change } = useFilters()
  const requestedDay = params.get('day') ?? ''
  const day = /^\d{4}-\d\d-\d\d$/.test(requestedDay) && !Number.isNaN(Date.parse(requestedDay)) ? requestedDay : ''
  const requestedTab = params.get('tab') ?? ''
  const tab = Object.hasOwn(TABS, requestedTab) ? (requestedTab as Tab) : 'upcoming'
  const open = params.get('open') ?? ''
  const close = () => change({ open: '', customer: '' })
  const linkTo = (id: string) => {
    const next = new URLSearchParams(params)
    next.set('open', id)
    return `?${next}`
  }

  const { data, isPending, isError, error, refetch, isPlaceholderData } = useQuery({
    queryKey: ['appointments', 'list', day || tab, page],
    queryFn: () => api.get<Page<Appointment>>('/appointments', { ...listFilter(tab, day, business.timezone), page }),
    placeholderData: keepPreviousData,
  })

  return (
    <>
      <PageHeader title="Appointments" subtitle={`Times are shown in ${business.timezone} time.`}>
        <Button onClick={() => change({ open: 'new' })}>
          <Plus className="size-4" aria-hidden /> New appointment
        </Button>
      </PageHeader>
      <div className="grid items-start gap-4 lg:grid-cols-2">
        <Card>
          <Calendar timeZone={business.timezone} selected={day} onSelect={(next) => change({ day: next })} />
        </Card>
        <Card>
          {day ? (
            <div className="mb-3 flex items-center justify-between gap-3">
              <h2 className="font-bold">{dayName(day)}</h2>
              <Button kind="secondary" onClick={() => change({ day: '' })}>
                Show all
              </Button>
            </div>
          ) : (
            <div role="group" aria-label="Show" className="mb-3 flex gap-1 border-b border-line">
              {Object.entries(TABS).map(([key, { label }]) => (
                <button
                  key={key}
                  type="button"
                  aria-pressed={key === tab}
                  onClick={() => change({ tab: key })}
                  className={`-mb-px min-h-10 border-b-2 px-3 text-sm font-semibold ${key === tab ? 'border-brand text-brand' : 'border-transparent text-muted'}`}
                >
                  {label}
                </button>
              ))}
            </div>
          )}
          {isPending ? (
            <Loading />
          ) : isError ? (
            <ErrorState error={error} retry={refetch} />
          ) : data.total === 0 ? (
            <EmptyState icon={CalendarDays} title={day ? 'Nothing booked on this day' : TABS[tab].empty}>
              Bookings made by the agent or your team appear here.
            </EmptyState>
          ) : (
            <div className={isPlaceholderData ? 'opacity-60' : ''}>
              <ul className="divide-y divide-line pb-4">
                {data.items.map((item) => (
                  <AppointmentRow key={item.id} appointment={item} to={linkTo(item.id)} />
                ))}
              </ul>
              <Pagination page={page} pageSize={data.page_size} total={data.total} onChange={(next) => change({ page: String(next) })} />
            </div>
          )}
        </Card>
      </div>
      {open === 'new' ? (
        <NewAppointmentDialog
          business={business}
          customerId={params.get('customer') ?? ''}
          day={day}
          onClose={close}
          onBooked={(id) => change({ open: id, customer: '' })}
        />
      ) : (
        open && <AppointmentDialog key={open} id={open} business={business} onClose={close} />
      )}
    </>
  )
}

export default function AppointmentsPage() {
  const business = useBusiness()
  if (business.isPending) return <Loading />
  if (business.isError) return <ErrorState error={business.error} retry={business.refetch} />
  return <Appointments business={business.data} />
}
