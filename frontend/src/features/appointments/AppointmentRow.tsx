import { ChevronRight, User } from 'lucide-react'
import { Link } from 'react-router'
import { Badge, type Tone } from '../../components/ui'
import { clockTime, customerName, dateTime, words } from '../../lib/format'
import { useBusiness } from '../../lib/queries'
import type { Appointment, AppointmentStatus } from '../../lib/types'

const TONES: Record<AppointmentStatus, Tone> = {
  pending: 'warn',
  confirmed: 'good',
  completed: 'info',
  cancelled: 'plain',
  no_show: 'bad',
}

export const StatusBadge = ({ status }: { status: AppointmentStatus }) => <Badge tone={TONES[status]}>{words(status)}</Badge>

/** `underDay` is for lists that already show the day above the row. Without it the customer is known instead. */
export function AppointmentRow({ appointment, to, underDay = false }: { appointment: Appointment; to: string; underDay?: boolean }) {
  const { data: business } = useBusiness()
  const start = (underDay ? clockTime : dateTime)(appointment.starts_at, business?.timezone)
  return (
    <li>
      <Link to={to} className="-mx-2 flex items-center gap-3 rounded-lg px-2 py-3 text-sm hover:bg-canvas">
        <span className="grid size-10 shrink-0 place-items-center rounded-full bg-blue-50 text-brand">
          <User className="size-5" aria-hidden />
        </span>
        <span className="min-w-0 flex-1">
          <span className={`block font-semibold ${appointment.status === 'pending' ? 'text-amber-800' : 'text-teal-dark'}`}>
            {start} – {clockTime(appointment.ends_at, business?.timezone)}
          </span>
          {underDay && <span className="block truncate font-semibold">{customerName(appointment.customer)}</span>}
          <span className="block truncate text-muted">{appointment.service.name}</span>
        </span>
        <StatusBadge status={appointment.status} />
        <ChevronRight className="size-4 shrink-0 text-muted" aria-hidden />
      </Link>
    </li>
  )
}
