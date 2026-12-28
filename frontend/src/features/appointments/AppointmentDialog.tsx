import { useMutation, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { Button, ConfirmDialog, Dialog, ErrorState, FormError, Loading } from '../../components/ui'
import { api } from '../../lib/api'
import { clockTime, customerName, dateTime, money } from '../../lib/format'
import { useRefresh } from '../../lib/queries'
import type { Appointment, AppointmentStatus, Business, CustomerProfile } from '../../lib/types'
import { AppointmentForm } from './AppointmentForm'
import { StatusBadge } from './AppointmentRow'

export function NewAppointmentDialog({ business, customerId, day, onClose, onBooked }: { business: Business; customerId: string; day: string; onClose: () => void; onBooked: (id: string) => void }) {
  const customer = useQuery({
    queryKey: ['customers', 'one', customerId],
    queryFn: () => api.get<CustomerProfile>(`/customers/${encodeURIComponent(customerId)}`),
    enabled: !!customerId,
  })
  return (
    <Dialog title="New appointment" onClose={onClose}>
      {customer.isLoading ? (
        <Loading />
      ) : (
        <AppointmentForm initialCustomer={customer.data} initialDay={day} timeZone={business.timezone} onDone={(saved) => onBooked(saved.id)} />
      )}
    </Dialog>
  )
}

export function AppointmentDialog({ id, business, onClose }: { id: string; business: Business; onClose: () => void }) {
  const [mode, setMode] = useState<'view' | 'edit' | 'cancel'>('view')
  const refresh = useRefresh()
  const { data: appointment, isPending, isError, error, refetch } = useQuery({
    queryKey: ['appointments', 'one', id],
    queryFn: () => api.get<Appointment>(`/appointments/${encodeURIComponent(id)}`),
  })
  const change = useMutation({
    mutationFn: (status: AppointmentStatus) =>
      api.patch<Appointment>(`/appointments/${id}`, { status, expected_updated_at: appointment?.updated_at }),
    onSuccess: () => setMode('view'),
    onSettled: () => refresh('appointments', 'dashboard'),
  })

  if (isPending || isError) {
    return (
      <Dialog title="Appointment" onClose={onClose}>
        {isPending ? <Loading /> : <ErrorState error={error} retry={refetch} />}
      </Dialog>
    )
  }
  const { customer, service, status } = appointment
  if (mode === 'cancel') {
    return (
      <ConfirmDialog
        title="Cancel this appointment?"
        action="Cancel appointment"
        busy={change.isPending}
        error={change.error}
        onConfirm={() => change.mutate('cancelled')}
        onClose={() => {
          change.reset()
          setMode('view')
        }}
      >
        {customerName(customer)}, {service.name}, {dateTime(appointment.starts_at, business.timezone)}. The time becomes free
        again. The customer is not told automatically.
      </ConfirmDialog>
    )
  }
  if (mode === 'edit') {
    return (
      <Dialog title={`Change ${customerName(customer)}'s appointment`} onClose={() => setMode('view')}>
        <AppointmentForm appointment={appointment} timeZone={business.timezone} onDone={() => setMode('view')} />
      </Dialog>
    )
  }

  const active = status === 'pending' || status === 'confirmed'
  const started = Date.parse(appointment.starts_at) <= Date.now()
  const facts = [
    ['Phone', <a href={`tel:${customer.phone}`} className="text-brand">{customer.phone}</a>],
    ['Service', `${service.name}${service.price ? `, ${money(service.price, business.currency)}` : ''}`],
    ['When', `${dateTime(appointment.starts_at, business.timezone)} – ${clockTime(appointment.ends_at, business.timezone)}`],
    [
      'Booked by',
      appointment.call_id ? (
        <Link to={`/calls/${appointment.call_id}`} className="text-brand">
          The AI agent, see the call
        </Link>
      ) : appointment.source === 'agent' ? (
        'The AI agent'
      ) : (
        'Your team'
      ),
    ],
    ['Notes', appointment.notes],
  ] as const
  const set = (next: AppointmentStatus, label: string, kind: 'primary' | 'secondary') => (
    <Button kind={kind} loading={change.isPending && change.variables === next} disabled={change.isPending} onClick={() => change.mutate(next)}>
      {label}
    </Button>
  )
  return (
    <Dialog title="Appointment" onClose={onClose}>
      <div className="flex items-center justify-between gap-3">
        <Link to={`/customers/${customer.id}`} className="text-lg font-semibold text-brand">
          {customerName(customer)}
        </Link>
        <StatusBadge status={status} />
      </div>
      <dl className="my-4 space-y-2.5 border-y border-line py-4 text-sm">
        {facts.map(
          ([label, value]) =>
            value && (
              <div key={label} className="grid grid-cols-[6rem_1fr] gap-3">
                <dt className="text-muted">{label}</dt>
                <dd className="break-words whitespace-pre-wrap">{value}</dd>
              </div>
            ),
        )}
      </dl>
      <FormError error={change.error} />
      <div className="mt-4 flex flex-wrap gap-2">
        {status === 'pending' && set('confirmed', 'Confirm', 'primary')}
        {status === 'confirmed' && started && set('completed', 'Mark as completed', 'primary')}
        {status === 'confirmed' && started && set('no_show', 'Did not come', 'secondary')}
        <Button kind="secondary" onClick={() => setMode('edit')}>
          {active ? 'Change' : 'Edit notes'}
        </Button>
        {active && (
          <Button kind="danger" onClick={() => setMode('cancel')}>
            Cancel appointment
          </Button>
        )}
      </div>
    </Dialog>
  )
}
