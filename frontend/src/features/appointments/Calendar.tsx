import { useQuery } from '@tanstack/react-query'
import { ChevronLeft, ChevronRight } from 'lucide-react'
import { useState } from 'react'
import { ErrorState } from '../../components/ui'
import { api } from '../../lib/api'
import { addDays, addMonths, dayName, dayOf, monthGrid, startOfDay } from '../../lib/days'
import type { Appointment, Page } from '../../lib/types'

/** Bookings per day. A busy month can take more than one page. */
async function countByDay(days: string[], timeZone: string) {
  const counts = new Map<string, number>()
  for (let page = 1, more = true; more; page++) {
    const result = await api.get<Page<Appointment>>('/appointments', {
      starts_from: startOfDay(days[0]!, timeZone),
      starts_before: startOfDay(addDays(days.at(-1)!, 1), timeZone),
      status: ['pending', 'confirmed', 'completed', 'no_show'],
      page,
      page_size: 100,
    })
    for (const { starts_at } of result.items) {
      const day = dayOf(starts_at, timeZone)
      counts.set(day, (counts.get(day) ?? 0) + 1)
    }
    more = page * result.page_size < result.total
  }
  return counts
}

const iconButton = 'grid size-10 place-items-center rounded-full hover:bg-canvas'

export function Calendar({ timeZone, selected, onSelect }: { timeZone: string; selected: string; onSelect: (day: string) => void }) {
  const today = dayOf(Date.now(), timeZone)
  const [month, setMonth] = useState((selected || today).slice(0, 7))
  const days = monthGrid(month)
  const { data: counts, error, refetch } = useQuery({
    queryKey: ['appointments', 'calendar', month, timeZone],
    queryFn: () => countByDay(days, timeZone),
  })

  return (
    <div>
      <div className="mb-3 flex items-center justify-between">
        <button type="button" className={iconButton} aria-label="Previous month" onClick={() => setMonth(addMonths(month, -1))}>
          <ChevronLeft className="size-5" aria-hidden />
        </button>
        <h2 className="text-lg font-semibold" aria-live="polite">
          {dayName(`${month}-01`, { month: 'long', year: 'numeric' })}
        </h2>
        <button type="button" className={iconButton} aria-label="Next month" onClick={() => setMonth(addMonths(month, 1))}>
          <ChevronRight className="size-5" aria-hidden />
        </button>
      </div>
      <div className="grid grid-cols-7 gap-1 text-center text-xs">
        {days.slice(0, 7).map((day) => (
          <span key={day} className="py-1 font-semibold text-muted" aria-hidden>
            {dayName(day, { weekday: 'short' })}
          </span>
        ))}
        {days.map((day) => {
          const count = counts?.get(day) ?? 0
          const chosen = day === selected
          return (
            <button
              key={day}
              type="button"
              aria-pressed={chosen}
              aria-current={day === today ? 'date' : undefined}
              aria-label={`${dayName(day)}, ${count === 1 ? '1 booking' : `${count} bookings`}`}
              onClick={() => onSelect(chosen ? '' : day)}
              className={`flex h-13 flex-col items-center justify-center gap-0.5 rounded-xl text-sm transition-colors ${
                chosen ? 'bg-night font-bold text-white' : 'hover:bg-canvas'
              } ${day === today && !chosen ? 'font-bold text-brand ring-1 ring-brand' : ''} ${
                day.startsWith(month) || chosen ? '' : 'text-muted/70'
              }`}
            >
              {Number(day.slice(8))}
              <span
                className={`min-w-5 rounded-full px-1 text-[11px] leading-4 font-semibold ${
                  count === 0 ? 'invisible' : chosen ? 'bg-voice text-night' : 'bg-teal-50 text-teal-dark'
                }`}
              >
                {count}
              </span>
            </button>
          )
        })}
      </div>
      {error && <ErrorState error={error} retry={refetch} />}
    </div>
  )
}
