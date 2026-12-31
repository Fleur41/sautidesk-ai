import { useQuery } from '@tanstack/react-query'
import { ArrowDown, ArrowRight, ArrowUp, History, Lightbulb, Phone, Plus, Sparkles } from 'lucide-react'
import { Link } from 'react-router'
import { Badge, buttonStyle, Card, EmptyState, ErrorState, Loading, PageHeader } from '../../components/ui'
import { Wave } from '../../components/Wave'
import { api } from '../../lib/api'
import { callerName } from '../../lib/format'
import { useAgent, useCall, useDashboard, useUser } from '../../lib/queries'
import type { Agent, Call, Dashboard, Metric, Notification, Page } from '../../lib/types'
import { CallRow } from '../calls/CallRow'
import { NotificationRow } from '../notifications/NotificationRow'

/** One of today's figures. All of it opens the list behind it. */
function Figure({ label, metric, to, moreIsBad = false }: { label: string; metric: Metric; to: string; moreIsBad?: boolean }) {
  const change = metric.today - metric.yesterday
  const good = change > 0 !== moreIsBad
  const Arrow = change > 0 ? ArrowUp : ArrowDown
  return (
    <div className="group relative bg-night px-5 py-4 transition-colors hover:bg-night-soft sm:px-8 sm:py-6">
      <dt className="text-sm text-slate-300">
        <Link to={to} className="flex items-center justify-between gap-2 -outline-offset-4 after:absolute after:inset-0">
          {label}
          <ArrowRight className="size-4 shrink-0 text-slate-500 transition-colors group-hover:text-voice" aria-hidden />
        </Link>
      </dt>
      <dd>
        <span className="block font-display text-4xl leading-tight font-medium tabular-nums sm:text-5xl">{metric.today}</span>
        <span className={`mt-1 flex items-center gap-1 text-xs ${change === 0 ? 'text-slate-400' : good ? 'text-voice' : 'text-red-300'}`}>
          {change === 0 ? (
            'Same as yesterday'
          ) : (
            <>
              <Arrow className="size-3 shrink-0" aria-hidden />
              {Math.abs(change)} {change > 0 ? 'more' : 'fewer'} than yesterday
            </>
          )}
        </span>
      </dd>
    </div>
  )
}

/** The agent and today's figures: what the owner opens this page to see. */
function FrontDesk({ data, agent }: { data: Dashboard; agent?: Agent }) {
  const live = data.live_calls.length
  return (
    <section className="overflow-hidden rounded-3xl bg-night text-white">
      <div className="grid items-center gap-x-10 gap-y-6 p-5 pt-7 sm:p-8 lg:grid-cols-[auto_minmax(0,1fr)] lg:py-11">
        <div>
          <p className="flex items-center gap-2 text-sm text-slate-300">
            <span className={`size-2 rounded-full ${data.agent_online ? 'bg-voice' : 'bg-slate-500'}`} aria-hidden />
            {live === 1 ? '1 live call' : `${live} live calls`}
          </p>
          <h2 className="mt-2 text-4xl leading-none font-medium sm:text-6xl">
            {data.agent_name} is {data.agent_online ? 'online' : 'offline'}
          </h2>
          <p className="mt-4 max-w-sm text-slate-300">
            {data.agent_online
              ? `Ready to answer calls${agent ? ` in ${agent.kiswahili_enabled ? 'English and Kiswahili' : 'English'}` : ''}.`
              : 'Callers will not reach the agent. It is switched off, or no phone number is linked yet.'}
          </p>
          <div className="mt-6 flex flex-wrap items-center gap-x-5 gap-y-3">
            <Link to="/live" className={buttonStyle('voice')}>
              View live calls <ArrowRight className="size-4" aria-hidden />
            </Link>
            <Link to="/appointments" className="py-2 text-sm text-slate-300 hover:underline">
              <strong className="text-white tabular-nums">{data.upcoming_this_week}</strong> bookings still to come this week
            </Link>
          </div>
        </div>
        {data.agent_online && <Wave bars={56} className="h-20 justify-between gap-1 max-sm:hidden lg:h-44" />}
      </div>
      <dl className="grid grid-cols-2 gap-px border-t border-white/10 bg-white/10 xl:grid-cols-4">
        <Figure label="Total calls" metric={data.total_calls} to="/calls" />
        <Figure label="Answered" metric={data.answered_calls} to="/calls?status=answered" />
        <Figure label="Missed" metric={data.missed_calls} to="/calls?status=unanswered" moreIsBad />
        <Figure label="Bookings made" metric={data.bookings_made} to="/appointments" />
      </dl>
    </section>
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
        <Link key={to} to={to} className="flex flex-col gap-3 rounded-2xl border border-line bg-white p-4 text-sm font-semibold">
          <Icon className="size-5 text-teal-dark" aria-hidden /> {label}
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
    <aside aria-label="Smart tip" className="mt-5 flex flex-wrap items-center gap-4 rounded-2xl bg-teal-50 p-5 sm:px-6">
      <Lightbulb className="size-6 shrink-0 text-teal-dark" aria-hidden />
      <div className="min-w-48 flex-1">
        <p className="font-semibold">Smart tip</p>
        <p className="text-sm text-muted">{tip.text}</p>
      </div>
      <Link to={`/settings?tab=${tip.tab}`} className={buttonStyle('secondary')}>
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

  return (
    <>
      <PageHeader title={`Welcome back${user ? `, ${user.full_name.split(' ')[0]}` : ''}`} subtitle="Here's what's happening today." />
      <FrontDesk data={data} agent={agent} />

      {data.live_calls.length > 0 && (
        <ul aria-label="Live now" className={`mt-5 grid gap-3 ${data.live_calls.length > 1 ? 'lg:grid-cols-2' : ''}`}>
          {data.live_calls.map((call) => (
            <LiveCall key={call.id} call={call} />
          ))}
        </ul>
      )}
      <QuickActions />
      {/* Only the owner can change the settings. */}
      {agent && user?.role === 'owner' && <SmartTip agent={agent} />}

      <div className="mt-5 grid items-start gap-5 xl:grid-cols-5">
        <Card className="min-w-0 xl:col-span-3">
          <div className="mb-2 flex items-baseline justify-between">
            <h2 className="text-xl font-semibold">Recent calls</h2>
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
        <Card className="min-w-0 xl:col-span-2">
          <div className="mb-2 flex items-baseline justify-between">
            <h2 className="text-xl font-semibold">Recent activity</h2>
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
    </>
  )
}
