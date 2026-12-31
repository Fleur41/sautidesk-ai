import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { CalendarDays, Plus } from 'lucide-react'
import { useState } from 'react'
import { Button, Card, EmptyState, ErrorState, Loading, PageHeader, Pagination, Tabs } from '../../components/ui'
import { api } from '../../lib/api'
import { addDays, dayName, dayOf, startOfDay } from '../../lib/days'
import { useFilters } from '../../lib/filters'
import { useBusiness, useDashboard } from '../../lib/queries'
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

/** The appointments in the order they came, split where the day changes. */
function byDay(items: Appointment[], timeZone: string) {
  const days: { day: string; items: Appointment[] }[] = []
  for (const item of items) {
    const day = dayOf(item.starts_at, timeZone)
    if (days.at(-1)?.day === day) days.at(-1)!.items.push(item)
    else days.push({ day, items: [item] })
  }
  return days
}

function Appointments({ business }: { business: Business }) {
  const { params, page, change } = useFilters()
  const requestedDay = params.get('day') ?? ''
  const day = /^\d{4}-\d\d-\d\d$/.test(requestedDay) && !Number.isNaN(Date.parse(requestedDay)) ? requestedDay : ''
  const requestedTab = params.get('tab') ?? ''
  const tab = Object.hasOwn(TABS, requestedTab) ? (requestedTab as Tab) : 'upcoming'
  const open = params.get('open') ?? ''
  const { data: dashboard } = useDashboard()
  const [picking, setPicking] = useState(false) // Small screens open the calendar only when asked.
  const today = dayOf(Date.now(), business.timezone)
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

  const count = data && !isPlaceholderData ? ` (${data.total})` : ''
  const labels = {
    upcoming: TABS.upcoming.label,
    past: TABS.past.label,
    cancelled: TABS.cancelled.label,
    [tab]: TABS[tab].label + count,
  }

  return (
    <>
      <PageHeader title="Appointments" subtitle={`Times are shown in ${business.timezone} time.`}>
        <Button className="max-sm:w-full" onClick={() => change({ open: 'new' })}>
          <Plus className="size-4" aria-hidden /> New appointment
        </Button>
      </PageHeader>
      <div className="mb-4 flex items-center justify-between gap-3 rounded-2xl bg-night p-4 text-white lg:hidden">
        <p>
          <span className="block text-xs text-slate-300">Still to come this week</span>
          <span className="font-display text-2xl font-medium">
            {dashboard ? `${dashboard.upcoming_this_week} ${dashboard.upcoming_this_week === 1 ? 'appointment' : 'appointments'}` : '…'}
          </span>
        </p>
        <Button kind="secondary" aria-expanded={picking} aria-controls="calendar" onClick={() => setPicking(!picking)}>
          <CalendarDays className="size-4" aria-hidden /> {picking ? 'Hide calendar' : 'Pick a day'}
        </Button>
      </div>
      <div className="grid grid-cols-1 items-start gap-4 lg:grid-cols-[20rem_minmax(0,1fr)] xl:grid-cols-[24rem_minmax(0,1fr)]">
        <Card id="calendar" className={picking ? '' : 'max-lg:hidden'}>
          <Calendar
            timeZone={business.timezone}
            selected={day}
            onSelect={(next) => {
              change({ day: next })
              setPicking(false)
            }}
          />
        </Card>
        <Card>
          {day ? (
            <div className="mb-3 flex items-center justify-between gap-3">
              <h2 className="text-lg font-semibold">{dayName(day)}</h2>
              <Button kind="secondary" onClick={() => change({ day: '' })}>
                Show all
              </Button>
            </div>
          ) : (
            <Tabs label="Show" tabs={labels} current={tab} onChange={(next) => change({ tab: next })} />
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
              {byDay(data.items, business.timezone).map((group) => (
                <section key={group.day} aria-label={dayName(group.day)} className="pb-4">
                  {!day && (
                    <h2 className="mt-2 text-lg font-semibold">
                      {group.day === today && 'Today · '}
                      {dayName(group.day)}
                    </h2>
                  )}
                  <ul className="divide-y divide-line">
                    {group.items.map((item) => (
                      <AppointmentRow key={item.id} appointment={item} to={linkTo(item.id)} underDay />
                    ))}
                  </ul>
                </section>
              ))}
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
