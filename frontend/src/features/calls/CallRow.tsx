import { ChevronRight, Phone, PhoneMissed } from 'lucide-react'
import { Link } from 'react-router'
import { Avatar, Badge, type Tone } from '../../components/ui'
import { callerName, dateTime, duration, LANGUAGES, words } from '../../lib/format'
import { useBusiness } from '../../lib/queries'
import type { Call, CallStatus } from '../../lib/types'

const TONES: Record<CallStatus, Tone> = {
  in_progress: 'good',
  completed: 'info',
  escalated: 'warn',
  missed: 'bad',
  failed: 'bad',
}
export const STATUS_LABELS: Record<CallStatus, string> = {
  in_progress: 'Live',
  completed: 'Completed',
  escalated: 'Needs a person',
  missed: 'Missed',
  failed: 'Dropped',
}

export function CallBadges({ call }: { call: Call }) {
  return (
    <span className="flex flex-wrap gap-1.5">
      {call.outcome && call.outcome !== 'no_action' && call.outcome !== call.status && (
        <Badge tone={call.outcome === 'booked' ? 'good' : 'plain'}>{words(call.outcome)}</Badge>
      )}
      <Badge tone={TONES[call.status]}>{STATUS_LABELS[call.status]}</Badge>
    </span>
  )
}

export function CallRow({ call }: { call: Call }) {
  const { data: business } = useBusiness()
  return (
    <li>
      <Link to={`/calls/${call.id}`} className="-mx-2 flex items-center gap-4 rounded-xl px-2 py-4 text-sm transition-colors hover:bg-canvas">
        {call.status === 'missed' ? (
          <Avatar icon={PhoneMissed} className="bg-red-50 text-red-700" />
        ) : (
          <Avatar name={call.customer?.name} icon={Phone} />
        )}
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <span className="text-base font-semibold">{callerName(call)}</span>
            <CallBadges call={call} />
          </div>
          {call.summary && <p className="mt-1 line-clamp-2 text-muted">{call.summary}</p>}
          <p className="mt-1 text-xs text-muted">
            {dateTime(call.started_at, business?.timezone)} · {LANGUAGES[call.language]}
            {call.duration_seconds !== null && ` · ${duration(call.duration_seconds)}`}
          </p>
        </div>
        <ChevronRight className="size-4 shrink-0 text-muted" aria-hidden />
      </Link>
    </li>
  )
}
