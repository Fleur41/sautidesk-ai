import { Card } from '../../components/ui'
import type { Totals } from '../../lib/types'

const RADIUS = 40
const LENGTH = 2 * Math.PI * RADIUS
const GAP = 2

/** The split of answered and missed calls. The numbers are written out, so colour is never needed to read it. */
export function CallBreakdown({ totals: { answered, missed } }: { totals: Totals }) {
  const total = answered + missed
  const parts = [
    { label: 'Answered', count: answered, stroke: 'stroke-teal', fill: 'bg-teal', from: 0 },
    { label: 'Missed', count: missed, stroke: 'stroke-missed', fill: 'bg-missed', from: answered },
  ]
  const gap = answered && missed ? GAP : 0
  return (
    <Card>
      <h2 className="mb-4 text-lg font-semibold">Call breakdown</h2>
      {total ? (
        <div className="flex flex-wrap items-center justify-center gap-6">
          <div className="relative size-48">
            <svg viewBox="0 0 100 100" className="size-full -rotate-90" aria-hidden>
              {parts.map(({ label, count, stroke, from }) =>
                count ? (
                  <circle
                    key={label}
                    cx={50}
                    cy={50}
                    r={RADIUS}
                    strokeWidth={9}
                    className={`fill-none ${stroke}`}
                    strokeDasharray={`${Math.max((count / total) * LENGTH - gap, 1)} ${LENGTH}`}
                    strokeDashoffset={(-from / total) * LENGTH}
                  />
                ) : null,
              )}
            </svg>
            <p className="absolute inset-0 flex flex-col items-center justify-center">
              <span className="font-display text-4xl font-medium">{Math.round((answered / total) * 100)}%</span>
              <span className="text-xs text-muted">answered</span>
            </p>
          </div>
          <dl className="min-w-32 space-y-2 text-sm">
            {parts.map(({ label, count, fill }) => (
              <div key={label} className="flex items-center gap-2">
                <dt className="flex flex-1 items-center gap-2 text-muted">
                  <span className={`size-2.5 rounded-full ${fill}`} aria-hidden /> {label}
                </dt>
                <dd className="font-semibold tabular-nums">{count}</dd>
              </div>
            ))}
          </dl>
        </div>
      ) : (
        <p className="py-6 text-center text-sm text-muted">No calls in this period.</p>
      )}
    </Card>
  )
}
