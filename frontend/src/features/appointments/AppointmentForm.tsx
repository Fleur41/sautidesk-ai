import { useMutation, useQuery } from '@tanstack/react-query'
import { type SubmitEvent, useState } from 'react'
import { Button, ErrorState, Field, FormError, inputStyle, Loading } from '../../components/ui'
import { api, ApiError } from '../../lib/api'
import { dayOf } from '../../lib/days'
import { clockTime } from '../../lib/format'
import { useRefresh, useServices } from '../../lib/queries'
import type { Appointment, Customer } from '../../lib/types'
import { CustomerPicker, type NewCustomer } from './CustomerPicker'

const sameTime = (a: string, b: string) => Date.parse(a) === Date.parse(b)

/** Books a new appointment, or changes the one it is given. */
export function AppointmentForm({
  appointment,
  initialCustomer = null,
  initialDay,
  timeZone,
  onDone,
}: {
  appointment?: Appointment
  initialCustomer?: Customer | null
  initialDay?: string
  timeZone: string
  onDone: (saved: Appointment) => void
}) {
  const today = dayOf(Date.now(), timeZone)
  const [original] = useState(appointment) // What the user saw when they started editing.
  const [customer, setCustomer] = useState<Customer | null>(original?.customer ?? initialCustomer)
  const [draft, setDraft] = useState<NewCustomer | null>(null)
  const [serviceId, setServiceId] = useState(original?.service.id ?? '')
  const [day, setDay] = useState(original ? dayOf(original.starts_at, timeZone) : initialDay && initialDay > today ? initialDay : today)
  const [startsAt, setStartsAt] = useState(original?.starts_at ?? '')
  const [status, setStatus] = useState('confirmed')
  const [notes, setNotes] = useState(original?.notes ?? '')
  const refresh = useRefresh()

  const movable = !original || original.status === 'pending' || original.status === 'confirmed'
  const services = useServices()
  const offered = services.data ?? []
  const options = original && !offered.some((s) => s.id === original.service.id) ? [original.service, ...offered] : offered

  const availability = useQuery({
    queryKey: ['appointments', 'availability', serviceId, day, original?.id],
    queryFn: () =>
      api.get<{ slots: string[] }>('/appointments/availability', { service_id: serviceId, day, appointment_id: original?.id }),
    enabled: movable && !!serviceId && !!day,
  })
  const slots = [...(availability.data?.slots ?? [])]
  // The time it has now can always be kept, even when it is past or between the usual steps.
  const unmoved = original && serviceId === original.service.id && day === dayOf(original.starts_at, timeZone)
  if (unmoved && !slots.some((slot) => sameTime(slot, original.starts_at))) {
    slots.push(original.starts_at)
    slots.sort((a, b) => Date.parse(a) - Date.parse(b))
  }
  const chosen = slots.find((slot) => startsAt && sameTime(slot, startsAt))

  const save = useMutation({
    mutationFn: async () => {
      if (original) {
        return api.patch<Appointment>(`/appointments/${original.id}`, {
          ...(movable && { service_id: serviceId, starts_at: chosen }),
          notes,
          expected_updated_at: original.updated_at,
        })
      }
      let who = customer
      if (!who) {
        who = await api.post<Customer>('/customers', draft)
        setCustomer(who) // If the booking fails now, trying again must not add them twice.
        setDraft(null)
      }
      return api.post<Appointment>('/appointments', {
        customer_id: who.id,
        service_id: serviceId,
        starts_at: chosen,
        status,
        notes,
      })
    },
    onSuccess: onDone,
    onSettled: () => refresh('appointments', 'dashboard', 'customers'),
  })
  const stale = save.error instanceof ApiError && save.error.code === 'stale_record'
  const ready = (customer || draft) && (!movable || chosen)
  /** The next thing to fill in, so that a locked button explains itself. */
  const nextStep = () => {
    if (!customer && !draft) return 'Choose a customer, or add a new one.'
    if (!movable || chosen) return ''
    if (!serviceId) return 'Choose a service to see the free times.'
    if (!day) return 'Choose a day to see the free times.'
    if (slots.length) return 'Choose a time.'
    return availability.isSuccess ? 'Choose another day. This one has no free times.' : ''
  }
  const hint = nextStep()
  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (ready) save.mutate()
  }

  if (services.isPending) return <Loading />
  if (services.isError) return <ErrorState error={services.error} retry={services.refetch} />
  return (
    <form onSubmit={submit} className="space-y-4">
      {!original && <CustomerPicker customer={customer} onChoose={setCustomer} draft={draft} onDraft={setDraft} />}
      {movable && (
        <>
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label="Service">
              <select className={inputStyle} required value={serviceId} onChange={(event) => setServiceId(event.target.value)}>
                <option value="" disabled>
                  Choose a service
                </option>
                {options.map((service) => (
                  <option key={service.id} value={service.id}>
                    {service.name} ({service.duration_minutes} min)
                  </option>
                ))}
              </select>
            </Field>
            <Field label="Day">
              <input type="date" className={inputStyle} required min={day && day < today ? day : today} value={day} onChange={(event) => setDay(event.target.value)} />
            </Field>
          </div>
          {serviceId && day && (
            <fieldset>
              <legend className="mb-1.5 text-sm font-medium">Time ({timeZone})</legend>
              {availability.isPending ? (
                <Loading label="Finding free times" />
              ) : availability.isError ? (
                <ErrorState error={availability.error} retry={availability.refetch} />
              ) : slots.length ? (
                <div className="grid max-h-44 grid-cols-4 gap-2 overflow-y-auto p-0.5 sm:grid-cols-5">
                  {slots.map((slot) => (
                    <label
                      key={slot}
                      className="grid min-h-10 cursor-pointer place-items-center rounded-lg border border-line text-sm tabular-nums hover:bg-canvas has-checked:border-brand has-checked:bg-brand has-checked:text-white has-focus-visible:ring-2 has-focus-visible:ring-brand/50"
                    >
                      <input type="radio" name="time" className="sr-only" checked={slot === chosen} onChange={() => setStartsAt(slot)} />
                      {clockTime(slot, timeZone)}
                    </label>
                  ))}
                </div>
              ) : (
                <p className="rounded-lg bg-canvas p-3 text-sm text-muted">No free times on this day. Try another one.</p>
              )}
            </fieldset>
          )}
        </>
      )}
      {!original && (
        <Field label="Status">
          <select className={inputStyle} value={status} onChange={(event) => setStatus(event.target.value)}>
            <option value="confirmed">Confirmed</option>
            <option value="pending">Pending</option>
          </select>
        </Field>
      )}
      <Field label="Notes">
        <textarea className={`${inputStyle} py-2`} rows={2} maxLength={5000} value={notes} onChange={(event) => setNotes(event.target.value)} />
      </Field>
      <FormError error={stale ? new Error('Someone else changed this appointment. Close it and open it again to see the change.') : save.error} />
      <p role="status" className="text-center text-sm text-muted empty:hidden">
        {hint}
      </p>
      <Button type="submit" className="w-full" loading={save.isPending} disabled={!ready || stale}>
        {original ? 'Save changes' : 'Book appointment'}
      </Button>
    </form>
  )
}
