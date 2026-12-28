import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { ChartLine } from 'lucide-react'
import { Card, EmptyState, ErrorState, inputStyle, Loading, PageHeader } from '../../components/ui'
import { api } from '../../lib/api'
import { useFilters } from '../../lib/filters'
import { duration, LANGUAGES, words } from '../../lib/format'
import type { Analytics, Totals } from '../../lib/types'
import { TrendChart } from './TrendChart'

const RANGES = [7, 30, 90]

function change(now: number, before: number): string {
  if (now === before) return 'Same as before'
  if (before === 0) return `${now} more than before`
  const percent = Math.round((Math.abs(now - before) / before) * 100)
  return `${percent}% ${now > before ? 'more' : 'fewer'} than before`
}

function Tile({ label, value, note, tone = 'text-muted' }: { label: string; value: string | number; note: string; tone?: string }) {
  return (
    <Card>
      <p className="text-sm text-muted">{label}</p>
      <p className="mt-1 text-3xl font-bold">{value}</p>
      <p className={`mt-1 text-xs ${tone}`}>{note}</p>
    </Card>
  )
}

function CountTile({ label, name, data, moreIsBad = false }: { label: string; name: keyof Totals; data: Analytics; moreIsBad?: boolean }) {
  const [now, before] = [data.totals[name], data.previous_totals[name]]
  const tone = now === before ? 'text-muted' : now > before !== moreIsBad ? 'text-emerald-700' : 'text-red-700'
  return <Tile label={label} value={now} note={change(now, before)} tone={tone} />
}

/** Ranked bars in one colour: the length is the count, and the number is written at the end. */
function Bars({ title, empty, rows }: { title: string; empty: string; rows: [string, number][] }) {
  const ranked = rows.toSorted((a, b) => b[1] - a[1])
  const most = Math.max(...ranked.map(([, count]) => count))
  return (
    <Card>
      <h2 className="mb-4 font-bold">{title}</h2>
      {ranked.length ? (
        <dl className="space-y-3 text-sm">
          {ranked.map(([label, count]) => (
            <div key={label}>
              <dt>{label}</dt>
              <dd className="mt-1 flex items-center gap-2">
                <span className="flex-1">
                  <span className="bar-end block h-3 bg-brand" style={{ width: `${(count / most) * 100}%` }} />
                </span>
                <span className="w-8 text-right font-semibold tabular-nums">{count}</span>
              </dd>
            </div>
          ))}
        </dl>
      ) : (
        <p className="py-6 text-center text-sm text-muted">{empty}</p>
      )}
    </Card>
  )
}

function Results({ data }: { data: Analytics }) {
  const { calls, answered, missed } = data.totals
  const finished = answered + missed
  return (
    <>
      <div className="grid grid-cols-2 gap-4 lg:grid-cols-5">
        <CountTile label="Calls" name="calls" data={data} />
        <Tile
          label="Answered"
          value={finished ? `${Math.round((answered / finished) * 100)}%` : '–'}
          note={`${answered} of ${finished} finished calls`}
        />
        <CountTile label="Missed" name="missed" data={data} moreIsBad />
        <CountTile label="Bookings made" name="bookings" data={data} />
        <Tile label="Average call" value={duration(data.average_duration_seconds)} note="Minutes and seconds" />
      </div>
      <Card className="mt-4">
        <h2 className="mb-3 font-bold">Calls and bookings per day</h2>
        <TrendChart days={data.days} />
      </Card>
      <div className="mt-4 grid items-start gap-4 md:grid-cols-2">
        <Bars title="Top services" empty="No bookings in this period." rows={data.top_services.map((s) => [s.name, s.bookings])} />
        <Bars
          title="How calls ended"
          empty="No finished calls in this period."
          rows={Object.entries(data.calls_by_outcome).map(([key, count]) => [
            key === 'no_action' ? 'No action taken' : key === 'escalated' ? 'Passed to a person' : words(key),
            count,
          ])}
        />
        <Bars title="Bookings by status" empty="No bookings in this period." rows={Object.entries(data.bookings_by_status).map(([key, count]) => [words(key), count])} />
        <Bars
          title="Languages"
          empty="No calls in this period."
          rows={calls ? Object.entries(data.calls_by_language).map(([key, count]) => [LANGUAGES[key as keyof typeof LANGUAGES], count]) : []}
        />
      </div>
    </>
  )
}

export default function AnalyticsPage() {
  const { params, change: setFilter } = useFilters()
  const requested = Number(params.get('days'))
  const days = RANGES.includes(requested) ? requested : 30
  const { data, isPending, isError, error, refetch, isPlaceholderData } = useQuery({
    queryKey: ['analytics', days],
    queryFn: () => api.get<Analytics>('/analytics', { days }),
    placeholderData: keepPreviousData,
  })
  return (
    <>
      <PageHeader title="Analytics" subtitle={`Compared with the ${days} days before.`}>
        <select aria-label="Period" className={`${inputStyle} w-auto!`} value={days} onChange={(event) => setFilter({ days: event.target.value })}>
          {RANGES.map((range) => (
            <option key={range} value={range}>
              Last {range} days
            </option>
          ))}
        </select>
      </PageHeader>
      {isPending ? (
        <Loading />
      ) : isError ? (
        <ErrorState error={error} retry={refetch} />
      ) : data.totals.calls + data.totals.bookings + data.previous_totals.calls + data.previous_totals.bookings === 0 ? (
        <Card>
          <EmptyState icon={ChartLine} title="Nothing to show yet">
            Trends appear here after the first calls and bookings.
          </EmptyState>
        </Card>
      ) : (
        <div className={isPlaceholderData ? 'opacity-60' : ''}>
          <Results data={data} />
        </div>
      )}
    </>
  )
}
