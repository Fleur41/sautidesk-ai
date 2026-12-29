import { useQuery } from '@tanstack/react-query'
import { ArrowDown, ArrowRight, ArrowUp, CalendarDays, Check, History, Lightbulb, Phone, PhoneMissed, Plus, Sparkles, type LucideIcon } from 'lucide-react'
import { Link } from 'react-router'
import { Badge, buttonStyle, Card, EmptyState, ErrorState, Loading, PageHeader } from '../../components/ui'
import { Wave } from '../../components/Wave'
import { api } from '../../lib/api'
import { callerName } from '../../lib/format'
import { useAgent, useCall, useDashboard, useUser } from '../../lib/queries'
import type { Agent, Call, Metric, Notification, Page } from '../../lib/types'
import { CallRow } from '../calls/CallRow'
import { NotificationRow } from '../notifications/NotificationRow'

function MetricCard({ label, metric, icon: Icon, colour, moreIsBad = false }: { label: string; metric: Metric; icon: LucideIcon; colour: string; moreIsBad?: boolean }) {
  const change = metric.today - metric.yesterday
  const good = change > 0 !== moreIsBad
  const Arrow = change > 0 ? ArrowUp : ArrowDown
  return (
    <Card className="flex gap-4 max-sm:flex-col max-sm:gap-2 max-sm:p-4! sm:items-center">
      <span className={`self-start rounded-full p-3 max-sm:p-2 sm:self-center ${colour}`}>
        <Icon className="size-5" aria-hidden />
      </span>
      <div>
        <p className="text-sm text-muted">{label}</p>
        <p className="text-2xl font-bold tabular-nums">{metric.today}</p>
        <p className={`flex items-center gap-1 text-xs ${change === 0 ? 'text-muted' : good ? 'text-emerald-700' : 'text-red-700'}`}>
          {change === 0 ? (
            'Same as yesterday'
          ) : (
            <>
              <Arrow className="size-3" aria-hidden />
              {Math.abs(change)} {change > 0 ? 'more' : 'fewer'} than yesterday
            </>
          )}
        </p>
      </div>
    </Card>
  )
}

function LiveCall({ call }: { call: Call }) {
  const { data } = useCall(call.id)
  const lastLine = data?.messages.at(-1)?.text
  return (
    <li>
      <Link to={`/live?call=${call.id}`} className="flex items-center gap-4 rounded-2xl border border-teal/30 bg-white p-4 hover:bg-teal-50">
        <span className="rounded-full bg-teal-50 p-3 text-teal">
          <Phone className="size-5" aria-hidden />
        </span>
        <span className="min-w-0 flex-1">
          <span className="block truncate font-semibold">{callerName(call)}</span>
          <span className="line-clamp-2 text-sm break-words text-muted">{lastLine ? `“${lastLine}”` : 'The call has just started.'}</span>
        </span>
        <Badge tone="good">Live</Badge>
      </Link>
    </li>
  )
}

const QUICK_ACTIONS = [
  { to: '/appointments?open=new', label: 'Add booking', icon: Plus },
  { to: '/calls', label: 'View calls', icon: History },
  { to: '/settings', label: 'Agent setup', icon: Sparkles },
]

/** Only on small screens. Larger ones have the menu in view. */
function QuickActions() {
  return (
    <nav aria-label="Quick actions" className="mt-4 grid grid-cols-3 gap-3 lg:hidden">
      {QUICK_ACTIONS.map(({ to, label, icon: Icon }) => (
        <Link key={to} to={to} className="flex flex-col gap-3 rounded-2xl bg-navy p-4 text-sm font-semibold text-white">
          <Icon className="size-5 text-teal-300" aria-hidden /> {label}
        </Link>
      ))}
    </nav>
  )
}

/** The first thing worth setting up that is still missing. */
function tipFor(agent: Agent) {
  if (!agent.escalation_phone) return { text: "Add your team's phone number, so callers who need a person can reach one.", tab: 'general' }
  if (!agent.knowledge.trim()) return { text: 'Tell the agent about parking, directions and house rules, so it can answer more questions.', tab: 'knowledge' }
  if (!agent.kiswahili_enabled) return { text: 'Offer Kiswahili, so callers can choose the language they prefer.', tab: 'language' }
}

function SmartTip({ agent }: { agent: Agent }) {
  const tip = tipFor(agent)
  return tip ? (
    <aside aria-label="Smart tip" className="mt-4 flex flex-wrap items-center gap-4 rounded-2xl bg-navy p-5 text-white">
      <Lightbulb className="size-6 shrink-0 text-amber-300" aria-hidden />
      <div className="min-w-48 flex-1">
        <p className="font-bold">Smart tip</p>
        <p className="text-sm text-slate-200">{tip.text}</p>
      </div>
      <Link to={`/settings?tab=${tip.tab}`} className={buttonStyle()}>
        Set up <ArrowRight className="size-4" aria-hidden />
      </Link>
    </aside>
  ) : null
}

export default function DashboardPage() {
  const { data: user } = useUser()
  const dashboard = useDashboard()
  const { data: agent } = useAgent()
  const activity = useQuery({
    queryKey: ['notifications', 'recent'],
    queryFn: () => api.get<Page<Notification>>('/notifications', { page_size: 4 }),
  })
  if (dashboard.isPending) return <Loading />
  if (dashboard.isError) return <ErrorState error={dashboard.error} retry={dashboard.refetch} />
  const data = dashboard.data
  const live = data.live_calls.length

  return (
    <>
      <PageHeader
        title="Dashboard"
        subtitle={`Welcome back${user ? `, ${user.full_name.split(' ')[0]}` : ''}. Here's what's happening today.`}
      />
      <div className="grid grid-cols-2 gap-3 sm:gap-4 xl:grid-cols-4">
        <MetricCard label="Total calls" metric={data.total_calls} icon={Phone} colour="bg-blue-50 text-blue-700" />
        <MetricCard label="Answered" metric={data.answered_calls} icon={Check} colour="bg-emerald-50 text-emerald-700" />
        <MetricCard label="Missed" metric={data.missed_calls} icon={PhoneMissed} colour="bg-red-50 text-red-600" moreIsBad />
        <MetricCard label="Bookings made" metric={data.bookings_made} icon={CalendarDays} colour="bg-violet-50 text-violet-700" />
      </div>

      {live > 0 && (
        <ul aria-label="Live now" className={`mt-4 grid gap-3 ${live > 1 ? 'lg:grid-cols-2' : ''}`}>
          {data.live_calls.map((call) => (
            <LiveCall key={call.id} call={call} />
          ))}
        </ul>
      )}
      <QuickActions />

      <div className="mt-4 grid gap-4 lg:grid-cols-5">
        <Card className={`flex flex-col lg:col-span-3 ${data.agent_online ? 'border-teal/30! bg-teal-50!' : ''}`}>
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-lg font-bold">
              {data.agent_name} is {data.agent_online ? 'online' : 'offline'}
            </h2>
            <Badge tone={live ? 'good' : 'plain'}>{live === 1 ? '1 live call' : `${live} live calls`}</Badge>
          </div>
          <p className="mt-1 text-sm text-muted">
            {data.agent_online
              ? `Ready to answer calls${agent ? ` in ${agent.kiswahili_enabled ? 'English and Kiswahili' : 'English'}` : ''}.`
              : 'Callers will not reach the agent. It is switched off, or no phone number is linked yet.'}
          </p>
          {data.agent_online && <Wave />}
          <div className="mt-6 flex flex-wrap items-center justify-between gap-3">
            <p className="text-sm">
              <strong className="tabular-nums">{data.upcoming_this_week}</strong> bookings still to come this week
            </p>
            <Link to="/live" className={buttonStyle()}>
              View live calls <ArrowRight className="size-4" aria-hidden />
            </Link>
          </div>
        </Card>
        <Card className="lg:col-span-2">
          <div className="flex items-center justify-between">
            <h2 className="font-bold">Recent activity</h2>
            <Link to="/notifications" className="text-sm font-semibold text-brand">
              See all
            </Link>
          </div>
          {activity.isPending ? (
            <Loading />
          ) : activity.isError ? (
            <ErrorState error={activity.error} retry={activity.refetch} />
          ) : activity.data.items.length ? (
            <ul className="divide-y divide-line">
              {activity.data.items.map((item) => (
                <NotificationRow key={item.id} item={item} />
              ))}
            </ul>
          ) : (
            <p className="py-10 text-center text-sm text-muted">Nothing yet.</p>
          )}
        </Card>
      </div>

      {/* Only the owner can change the settings. */}
      {agent && user?.role === 'owner' && <SmartTip agent={agent} />}

      <Card className="mt-4">
        <div className="flex items-center justify-between">
          <h2 className="font-bold">Recent calls</h2>
          <Link to="/calls" className="text-sm font-semibold text-brand">
            See all
          </Link>
        </div>
        {data.recent_calls.length ? (
          <ul className="divide-y divide-line">
            {data.recent_calls.map((call) => (
              <CallRow key={call.id} call={call} />
            ))}
          </ul>
        ) : (
          <EmptyState icon={Phone} title="No calls yet">
            Finished calls appear here with a short summary.
          </EmptyState>
        )}
      </Card>
    </>
  )
}
