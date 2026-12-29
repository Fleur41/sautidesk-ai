import { useQuery } from '@tanstack/react-query'
import { ArrowDown, ArrowRight, ArrowUp, CalendarDays, Check, Lightbulb, Phone, PhoneMissed, type LucideIcon } from 'lucide-react'
import { Link } from 'react-router'
import { Badge, buttonStyle, Card, EmptyState, ErrorState, Loading, PageHeader } from '../../components/ui'
import { api } from '../../lib/api'
import { useAgent, useDashboard, useUser } from '../../lib/queries'
import type { Agent, Metric, Notification, Page } from '../../lib/types'
import { CallRow } from '../calls/CallRow'
import { NotificationRow } from '../notifications/NotificationRow'

function MetricCard({ label, metric, icon: Icon, colour, moreIsBad = false }: { label: string; metric: Metric; icon: LucideIcon; colour: string; moreIsBad?: boolean }) {
  const change = metric.today - metric.yesterday
  const good = change > 0 !== moreIsBad
  const Arrow = change > 0 ? ArrowUp : ArrowDown
  return (
    <Card className="flex items-center gap-4">
      <span className={`rounded-full p-3 ${colour}`}>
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

const BARS = [30, 55, 80, 45, 95, 60, 35, 75, 100, 50, 85, 40, 65, 90, 55, 30, 70, 45, 85, 60, 35, 50]

function Wave() {
  return (
    <div className="wave my-auto flex h-20 items-center justify-center gap-1.5" aria-hidden>
      {BARS.map((height, index) => (
        <span key={index} className="w-1.5 rounded-full bg-teal" style={{ height: `${height}%`, animationDelay: `${index * -130}ms` }} />
      ))}
    </div>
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
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <MetricCard label="Total calls" metric={data.total_calls} icon={Phone} colour="bg-blue-50 text-blue-700" />
        <MetricCard label="Answered" metric={data.answered_calls} icon={Check} colour="bg-emerald-50 text-emerald-700" />
        <MetricCard label="Missed" metric={data.missed_calls} icon={PhoneMissed} colour="bg-red-50 text-red-600" moreIsBad />
        <MetricCard label="Bookings made" metric={data.bookings_made} icon={CalendarDays} colour="bg-violet-50 text-violet-700" />
      </div>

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
