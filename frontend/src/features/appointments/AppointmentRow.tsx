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

export function AppointmentRow({ appointment, to }: { appointment: Appointment; to: string }) {
  const { data: business } = useBusiness()
  return (
    <li>
      <Link to={to} className="-mx-2 flex items-center justify-between gap-4 rounded-lg px-2 py-3 text-sm hover:bg-canvas">
        <span className="min-w-0">
          <span className="block truncate font-semibold">{customerName(appointment.customer)}</span>
          <span className="block text-muted">{appointment.service.name}</span>
          <span className="block text-xs text-muted">
            {dateTime(appointment.starts_at, business?.timezone)} – {clockTime(appointment.ends_at, business?.timezone)}
          </span>
        </span>
        <StatusBadge status={appointment.status} />
      </Link>
    </li>
  )
}
