import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Button, Field, FormError, inputStyle, SearchBox } from '../../components/ui'
import { api } from '../../lib/api'
import { customerName } from '../../lib/format'
import type { Customer, CustomerProfile, Page } from '../../lib/types'

export type NewCustomer = { name: string; phone: string }

/** Choose who the booking is for, or give the details of someone new. */
export function CustomerPicker({
  customer,
  onChoose,
  draft,
  onDraft,
}: {
  customer: Customer | null
  onChoose: (customer: Customer | null) => void
  draft: NewCustomer | null
  onDraft: (draft: NewCustomer | null) => void
}) {
  const [q, setQ] = useState('')
  const { data, error } = useQuery({
    queryKey: ['customers', 'pick', q],
    queryFn: () => api.get<Page<CustomerProfile>>('/customers', { q, page_size: 5, sort: q ? 'name' : '-created_at' }),
    placeholderData: keepPreviousData,
    enabled: !customer && !draft,
  })

  if (customer) {
    return (
      <div className="flex items-center justify-between gap-3 rounded-lg border border-line p-3 text-sm">
        <span>
          <span className="block font-semibold">{customerName(customer)}</span>
          <span className="text-muted">{customer.phone}</span>
        </span>
        <Button kind="secondary" onClick={() => onChoose(null)}>
          Change
        </Button>
      </div>
    )
  }
  if (draft) {
    return (
      <div className="space-y-3 rounded-lg border border-line p-3">
        <Field label="Customer name">
          <input
            className={inputStyle}
            required
            maxLength={120}
            value={draft.name}
            onChange={(event) => onDraft({ ...draft, name: event.target.value })}
          />
        </Field>
        <Field label="Phone number" hint="A number from another country needs its + code.">
          <input
            className={inputStyle}
            type="tel"
            required
            minLength={5}
            maxLength={30}
            value={draft.phone}
            onChange={(event) => onDraft({ ...draft, phone: event.target.value })}
          />
        </Field>
        <button type="button" className="py-1 text-sm font-semibold text-brand" onClick={() => onDraft(null)}>
          Choose an existing customer
        </button>
      </div>
    )
  }
  return (
    <div className="space-y-2">
      <SearchBox label="Search customers" value={q} onChange={setQ} />
      <FormError error={error} />
      <ul className="divide-y divide-line rounded-lg border border-line text-sm">
        {data?.items.map((item) => (
          <li key={item.id}>
            <button type="button" className="flex min-h-10 w-full items-center justify-between gap-3 px-3 text-left hover:bg-canvas" onClick={() => onChoose(item)}>
              <span className="truncate font-medium">{customerName(item)}</span>
              {item.name && <span className="text-muted">{item.phone}</span>}
            </button>
          </li>
        ))}
        {data?.total === 0 && <li className="p-3 text-muted">No customers found.</li>}
      </ul>
      <button type="button" className="py-1 text-sm font-semibold text-brand" onClick={() => onDraft({ name: '', phone: '' })}>
        Add a new customer
      </button>
    </div>
  )
}
