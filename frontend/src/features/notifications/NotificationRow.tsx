import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Bell, CalendarCheck, CalendarClock, CalendarX, Hand, PhoneMissed, type LucideIcon } from 'lucide-react'
import { Link } from 'react-router'
import { api } from '../../lib/api'
import { timeAgo } from '../../lib/format'
import type { Notification } from '../../lib/types'

const ICONS: Record<string, [LucideIcon, string]> = {
  missed_call: [PhoneMissed, 'bg-red-50 text-red-600'],
  escalation: [Hand, 'bg-amber-50 text-amber-700'],
  appointment_created: [CalendarCheck, 'bg-emerald-50 text-emerald-700'],
  appointment_changed: [CalendarClock, 'bg-teal-50 text-teal-dark'],
  appointment_cancelled: [CalendarX, 'bg-slate-100 text-slate-600'],
  appointment_reminder: [CalendarClock, 'bg-teal-50 text-teal-dark'],
}

export function NotificationRow({ item }: { item: Notification }) {
  const [Icon, colour] = ICONS[item.type] ?? [Bell, 'bg-slate-100 text-slate-600']
  const client = useQueryClient()
  const read = useMutation({
    mutationFn: () => api.post(`/notifications/${item.id}/read`),
    onSuccess: () => client.invalidateQueries({ queryKey: ['notifications'] }),
  })
  const markRead = () => {
    if (!item.read_at) read.mutate()
  }
  const link = item.data.appointment_id
    ? `/appointments?open=${item.data.appointment_id}`
    : item.data.call_id && `/calls/${item.data.call_id}`
  return (
    <li className="flex items-start gap-3 py-3">
      <span className={`rounded-full p-2 ${colour}`}>
        <Icon className="size-4" aria-hidden />
      </span>
      <div className="min-w-0 flex-1 text-sm">
        <p className={item.read_at ? '' : 'font-semibold'}>
          {link ? (
            <Link to={link} onClick={markRead} className="hover:underline">
              {item.title}
            </Link>
          ) : (
            item.title
          )}
        </p>
        <p className="break-words text-muted">{item.body}</p>
      </div>
      <div className="flex shrink-0 flex-col items-end gap-1 text-xs text-muted">
        <time dateTime={item.created_at}>{timeAgo(item.created_at)}</time>
        {!item.read_at && (
          <button type="button" onClick={markRead} disabled={read.isPending} className="py-1 font-semibold text-brand">
            Mark as read
          </button>
        )}
      </div>
    </li>
  )
}
