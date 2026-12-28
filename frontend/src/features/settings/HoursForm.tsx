import { useMutation, useQueryClient } from '@tanstack/react-query'
import { X } from 'lucide-react'
import { type SubmitEvent, useState } from 'react'
import { Checkbox, inputStyle } from '../../components/ui'
import { api } from '../../lib/api'
import { useRefresh } from '../../lib/queries'
import type { OpeningHours } from '../../lib/types'
import { SaveBar } from './SettingsForm'

const DAYS = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday']

/** What is wrong with the week, in words, or null. The server checks the same rules. */
export function hoursProblem(hours: OpeningHours[]): string | null {
  for (const [weekday, name] of DAYS.entries()) {
    const day = hours.filter((h) => h.weekday === weekday).sort((a, b) => a.opens_at.localeCompare(b.opens_at))
    for (const [index, { opens_at, closes_at }] of day.entries()) {
      if (closes_at <= opens_at) return `${name}: the closing time must be after the opening time.`
      if (index && opens_at < day[index - 1]!.closes_at) return `${name}: the opening times overlap.`
    }
  }
  return null
}

export function HoursForm({ saved }: { saved: OpeningHours[] }) {
  const [draft, setDraft] = useState<OpeningHours[] | null>(null)
  const client = useQueryClient()
  const refresh = useRefresh()
  const save = useMutation({
    mutationFn: async (hours: OpeningHours[]) => {
      const problem = hoursProblem(hours)
      if (problem) throw new Error(problem)
      return api.put<OpeningHours[]>('/business/hours', { hours })
    },
    onSuccess: (result) => {
      client.setQueryData(['hours'], result)
      setDraft(null)
      void refresh('appointments')
    },
  })
  const hours = (draft ?? saved).map((h) => ({ ...h, opens_at: h.opens_at.slice(0, 5), closes_at: h.closes_at.slice(0, 5) }))
  const change = (index: number, next: Partial<OpeningHours>) => setDraft(hours.map((h, i) => (i === index ? { ...h, ...next } : h)))
  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    save.mutate(hours)
  }

  return (
    <form onSubmit={submit}>
      <p className="mb-2 text-sm text-muted">The agent only books inside these hours. Bookings you already have are not changed.</p>
      <fieldset disabled={save.isPending} className="divide-y divide-line">
        {DAYS.map((name, weekday) => {
          const open = hours.flatMap((h, index) => (h.weekday === weekday ? [{ ...h, index }] : []))
          return (
            <div key={name} className="grid gap-3 py-3 sm:grid-cols-[9rem_1fr]">
              <div className="sm:pt-2.5">
                <Checkbox
                  label={name}
                  checked={open.length > 0}
                  onChange={(event) =>
                    setDraft(
                      event.target.checked
                        ? [...hours, { weekday, opens_at: '09:00', closes_at: '17:00' }]
                        : hours.filter((h) => h.weekday !== weekday),
                    )
                  }
                />
              </div>
              <div className="space-y-2">
                {open.length === 0 && <p className="text-sm text-muted sm:pt-2.5">Closed</p>}
                {open.map(({ index, opens_at, closes_at }, position) => (
                  <div key={position} className="flex items-center gap-2 text-sm">
                    <input type="time" required aria-label={`${name} opens`} className={`${inputStyle} max-w-32`} value={opens_at} onChange={(event) => change(index, { opens_at: event.target.value })} />
                    to
                    <input type="time" required aria-label={`${name} closes`} className={`${inputStyle} max-w-32`} value={closes_at} onChange={(event) => change(index, { closes_at: event.target.value })} />
                    {open.length > 1 && (
                      <button type="button" className="rounded-lg p-2 text-muted hover:bg-canvas" aria-label={`Remove ${name} ${opens_at} to ${closes_at}`} onClick={() => setDraft(hours.filter((_, i) => i !== index))}>
                        <X className="size-4" aria-hidden />
                      </button>
                    )}
                  </div>
                ))}
                {open.length > 0 && open.length < 4 && (
                  <button type="button" className="py-1 text-sm font-semibold text-brand" onClick={() => setDraft([...hours, { weekday, opens_at: '', closes_at: '' }])}>
                    Add another time
                  </button>
                )}
              </div>
            </div>
          )
        })}
      </fieldset>
      <SaveBar dirty={draft !== null} saving={save.isPending} saved={save.isSuccess} error={save.error} />
    </form>
  )
}
