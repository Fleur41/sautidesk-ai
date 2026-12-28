import { useMutation } from '@tanstack/react-query'
import type { SubmitEvent } from 'react'
import { Button, Dialog, Field, FormError, inputStyle } from '../../components/ui'
import { api } from '../../lib/api'
import { LANGUAGES } from '../../lib/format'
import { useRefresh } from '../../lib/queries'
import type { CustomerProfile } from '../../lib/types'

export function CustomerDialog({ customer, onClose, onSaved }: { customer?: CustomerProfile; onClose: () => void; onSaved: (id: string) => void }) {
  const refresh = useRefresh()
  const save = useMutation({
    mutationFn: (form: FormData) => {
      const body = { ...Object.fromEntries(form), email: String(form.get('email')).trim() || null }
      return customer
        ? api.patch<{ id: string }>(`/customers/${customer.id}`, body)
        : api.post<{ id: string }>('/customers', body)
    },
    onSuccess: async ({ id }) => {
      await refresh('customers', 'appointments', 'calls', 'call', 'dashboard')
      onSaved(id)
    },
  })
  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    save.mutate(new FormData(event.currentTarget))
  }
  return (
    <Dialog title={customer ? 'Edit customer' : 'Add customer'} onClose={onClose}>
      <form onSubmit={submit} className="space-y-4">
        <Field label="Name">
          <input name="name" className={inputStyle} required maxLength={120} defaultValue={customer?.name} />
        </Field>
        <Field label="Phone number" hint="A number from another country needs its + code.">
          <input name="phone" type="tel" className={inputStyle} required minLength={5} maxLength={30} defaultValue={customer?.phone} />
        </Field>
        <Field label="Email (optional)">
          <input name="email" type="email" className={inputStyle} defaultValue={customer?.email ?? ''} />
        </Field>
        <Field label="Language">
          <select name="language" className={inputStyle} defaultValue={customer?.language ?? 'en'}>
            {Object.entries(LANGUAGES).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </Field>
        <Field label="Notes">
          <textarea name="notes" className={`${inputStyle} py-2`} rows={3} maxLength={5000} defaultValue={customer?.notes} />
        </Field>
        <FormError error={save.error} />
        <Button type="submit" className="w-full" loading={save.isPending}>
          {customer ? 'Save changes' : 'Add customer'}
        </Button>
      </form>
    </Dialog>
  )
}
