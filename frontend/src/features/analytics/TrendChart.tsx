import { type KeyboardEvent, type PointerEvent, useState } from 'react'
import { dayName } from '../../lib/days'
import type { Analytics } from '../../lib/types'

// Checked for colour-blind readers against white. The legend and the table also name each line.
const SERIES = [
  { key: 'calls', label: 'Calls', stroke: 'stroke-brand', fill: 'bg-brand' },
  { key: 'bookings', label: 'Bookings', stroke: 'stroke-teal', fill: 'bg-teal' },
] as const

/** Round steps for the axis, from 0 to at least `max`, in whole numbers. */
export function axisTicks(max: number): number[] {
  const rough = Math.max(1, max / 4)
  const power = 10 ** Math.floor(Math.log10(rough))
  const step = Math.max(1, [1, 2, 5, 10].map((n) => n * power).find((n) => n >= rough)!)
  const ticks = [0]
  while (ticks.at(-1)! < Math.max(max, 1)) ticks.push(ticks.at(-1)! + step)
  return ticks
}

const shortDay = (day: string) => dayName(day, { day: 'numeric', month: 'short' })

export function TrendChart({ days }: { days: Analytics['days'] }) {
  const [active, setActive] = useState<number | null>(null)
  const ticks = axisTicks(Math.max(...days.flatMap((day) => SERIES.map(({ key }) => day[key]))))
  const top = ticks.at(-1)!
  const last = days.length - 1
  const x = (index: number) => (last ? (index / last) * 100 : 50)
  const y = (value: number) => 100 - (value / top) * 100
  const shown = active === null ? undefined : days[active]
  const labels = [...new Set([0, 0.25, 0.5, 0.75, 1].map((part) => Math.round(part * last)))]

  const point = (event: PointerEvent<HTMLDivElement>) => {
    const box = event.currentTarget.getBoundingClientRect()
    setActive(Math.min(last, Math.max(0, Math.round(((event.clientX - box.left) / box.width) * last))))
  }
  const step = (event: KeyboardEvent) => {
    const move = { ArrowLeft: -1, ArrowRight: 1 }[event.key]
    if (!move) return
    event.preventDefault()
    setActive((index) => Math.min(last, Math.max(0, (index ?? last) + move)))
  }

  return (
    <div>
      <ul className="mb-4 flex gap-5 text-sm text-muted">
        {SERIES.map(({ key, label, fill }) => (
          <li key={key} className="flex items-center gap-2">
            <span className={`h-0.5 w-4 rounded-full ${fill}`} aria-hidden /> {label}
          </li>
        ))}
      </ul>
      <div className="flex gap-3">
        <div className="relative h-56 w-7 shrink-0 text-right text-xs text-muted tabular-nums" aria-hidden>
          {ticks.map((tick) => (
            <span key={tick} className="absolute right-0 -translate-y-1/2" style={{ top: `${y(tick)}%` }}>
              {tick}
            </span>
          ))}
        </div>
        <div className="min-w-0 flex-1">
          <div
            role="group"
            tabIndex={0}
            aria-label="Calls and bookings per day. Use the left and right arrow keys to read each day."
            className="relative h-56 touch-pan-y"
            onPointerMove={point}
            onPointerDown={point}
            onPointerLeave={() => setActive(null)}
            onFocus={() => setActive((index) => index ?? last)}
            onBlur={() => setActive(null)}
            onKeyDown={step}
          >
            {ticks.map((tick) => (
              <span key={tick} className="absolute inset-x-0 h-px bg-line" style={{ top: `${y(tick)}%` }} />
            ))}
            {active !== null && <span className="absolute inset-y-0 w-px bg-muted" style={{ left: `${x(active)}%` }} />}
            <svg viewBox="0 0 100 100" preserveAspectRatio="none" className="absolute inset-0 size-full overflow-visible" aria-hidden>
              {SERIES.map(({ key, stroke }) => (
                <polyline
                  key={key}
                  points={days.map((day, index) => `${x(index)},${y(day[key])}`).join(' ')}
                  className={`fill-none ${stroke}`}
                  strokeWidth={2}
                  strokeLinejoin="round"
                  strokeLinecap="round"
                  vectorEffect="non-scaling-stroke"
                />
              ))}
            </svg>
            {SERIES.map(({ key, fill }) => (
              <span
                key={key}
                className={`absolute size-2.5 -translate-1/2 rounded-full ring-2 ring-white ${fill}`}
                style={{ left: `${x(active ?? last)}%`, top: `${y((shown ?? days[last]!)[key])}%` }}
              />
            ))}
            {shown && (
              <div
                role="status"
                className={`pointer-events-none absolute top-0 z-10 min-w-32 rounded-lg border border-line bg-white p-3 text-xs shadow-lg ${x(active!) > 50 ? '-translate-x-[calc(100%+0.75rem)]' : 'translate-x-3'}`}
                style={{ left: `${x(active!)}%` }}
              >
                <p className="mb-1.5 whitespace-nowrap text-muted">{dayName(shown.day, { weekday: 'short', day: 'numeric', month: 'short' })}</p>
                {SERIES.map(({ key, label, fill }) => (
                  <p key={key} className="flex items-center gap-2">
                    <span className={`h-0.5 w-3 rounded-full ${fill}`} aria-hidden />
                    <strong className="text-sm">{shown[key]}</strong> <span className="text-muted">{label}</span>
                  </p>
                ))}
              </div>
            )}
          </div>
          <div className="relative mt-2 h-4 text-xs whitespace-nowrap text-muted" aria-hidden>
            {labels.map((index) => (
              <span
                key={index}
                className={`absolute ${index === 0 ? '' : index === last ? '-translate-x-full' : '-translate-x-1/2 max-sm:hidden'}`}
                style={{ left: `${x(index)}%` }}
              >
                {shortDay(days[index]!.day)}
              </span>
            ))}
          </div>
        </div>
      </div>
      <details className="mt-4 text-sm">
        <summary className="cursor-pointer py-1 font-semibold text-brand">Show as a table</summary>
        <div className="mt-2 max-h-72 overflow-auto" tabIndex={0} role="region" aria-label="Calls and bookings per day">
          <table className="w-full text-right tabular-nums">
            <thead className="sticky top-0 bg-white text-xs text-muted">
              <tr>
                <th className="py-2 text-left">Day</th>
                <th>Calls</th>
                <th>Answered</th>
                <th>Missed</th>
                <th>Bookings</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {days.toReversed().map((day) => (
                <tr key={day.day}>
                  <th className="py-1.5 text-left font-normal">{shortDay(day.day)}</th>
                  <td>{day.calls}</td>
                  <td>{day.answered}</td>
                  <td>{day.missed}</td>
                  <td>{day.bookings}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </div>
  )
}
