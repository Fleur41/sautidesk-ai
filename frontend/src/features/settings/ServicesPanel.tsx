import { useMutation, useQuery } from '@tanstack/react-query'
import { Plus, Tags } from 'lucide-react'
import { type SubmitEvent, useState } from 'react'
import { Badge, Button, Dialog, EmptyState, ErrorState, Field, FormError, inputStyle, Loading } from '../../components/ui'
import { api } from '../../lib/api'
import { money } from '../../lib/format'
import { useRefresh } from '../../lib/queries'
import type { Service } from '../../lib/types'

function ServiceDialog({ service, currency, onClose }: { service?: Service; currency: string; onClose: () => void }) {
  const refresh = useRefresh()
  const save = useMutation({
    mutationFn: (form: FormData) => {
      const body = {
        name: form.get('name'),
        description: form.get('description'),
        duration_minutes: Number(form.get('duration')),
        price: form.get('price') || null,
      }
      return service ? api.patch(`/services/${service.id}`, body) : api.post('/services', body)
    },
    onSuccess: async () => {
      await refresh('services', 'appointments')
      onClose()
    },
  })
  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    save.mutate(new FormData(event.currentTarget))
  }
  return (
    <Dialog title={service ? 'Edit service' : 'Add service'} onClose={onClose}>
      <form onSubmit={submit} className="space-y-4">
        <Field label="Name">
          <input name="name" className={inputStyle} required maxLength={120} defaultValue={service?.name} />
        </Field>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="Length in minutes" hint={service ? 'Bookings you already have keep their length.' : undefined}>
            <input name="duration" type="number" className={inputStyle} required min={5} max={720} defaultValue={service?.duration_minutes ?? 30} />
          </Field>
          <Field label={`Price in ${currency} (optional)`}>
            <input name="price" type="number" className={inputStyle} min={0} max={9999999999} step={0.01} defaultValue={service?.price ?? ''} />
          </Field>
        </div>
        <Field label="Description" hint="The agent uses this to answer questions.">
          <textarea name="description" className={`${inputStyle} py-2`} rows={3} maxLength={5000} defaultValue={service?.description} />
        </Field>
        <FormError error={save.error} />
        <Button type="submit" className="w-full" loading={save.isPending}>
          {service ? 'Save changes' : 'Add service'}
        </Button>
      </form>
    </Dialog>
  )
}

export function ServicesPanel({ currency, canEdit }: { currency: string; canEdit: boolean }) {
  const [editing, setEditing] = useState<Service | 'new' | null>(null)
  const refresh = useRefresh()
  const { data, isPending, isError, error, refetch } = useQuery({
    queryKey: ['services', 'all'],
    queryFn: () => api.get<Service[]>('/services', { include_inactive: true }),
  })
  const toggle = useMutation({
    mutationFn: ({ id, active }: Service) => api.patch(`/services/${id}`, { active: !active }),
    onSettled: () => refresh('services'),
  })
  if (isPending) return <Loading />
  if (isError) return <ErrorState error={error} retry={refetch} />
  return (
    <>
      <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
        <p className="text-sm text-muted">What customers can book.</p>
        {canEdit && (
          <Button onClick={() => setEditing('new')}>
            <Plus className="size-4" aria-hidden /> Add service
          </Button>
        )}
      </div>
      <FormError error={toggle.error} />
      {data.length === 0 ? (
        <EmptyState icon={Tags} title="No services yet">
          The agent cannot book anything until you add one.
        </EmptyState>
      ) : (
        <ul className="divide-y divide-line">
          {data.map((service) => (
            <li key={service.id} className="flex flex-wrap items-center justify-between gap-3 py-3 text-sm">
              <div className="min-w-0 flex-1">
                <p className="flex items-center gap-2 font-semibold">
                  {service.name} {!service.active && <Badge>Not offered</Badge>}
                </p>
                <p className="text-muted">
                  {service.duration_minutes} min{service.price && ` · ${money(service.price, currency)}`}
                </p>
                {service.description && <p className="mt-1 break-words text-muted">{service.description}</p>}
              </div>
              {canEdit && (
                <div className="flex gap-2">
                  <Button kind="secondary" aria-label={`Edit ${service.name}`} onClick={() => setEditing(service)}>
                    Edit
                  </Button>
                  <Button
                    kind="secondary"
                    aria-label={`${service.active ? 'Stop offering' : 'Offer'} ${service.name}`}
                    loading={toggle.isPending && toggle.variables.id === service.id}
                    onClick={() => toggle.mutate(service)}
                  >
                    {service.active ? 'Stop offering' : 'Offer again'}
                  </Button>
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      {editing && <ServiceDialog service={editing === 'new' ? undefined : editing} currency={currency} onClose={() => setEditing(null)} />}
    </>
  )
}
