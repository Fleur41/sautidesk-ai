import { useQuery } from '@tanstack/react-query'
import {
  ArrowLeft,
  Bell,
  BookOpen,
  Building2,
  ChevronRight,
  CircleQuestionMark,
  Clock,
  Languages,
  type LucideIcon,
  Sparkles,
  Tag,
} from 'lucide-react'
import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { Badge, Card, ErrorState, Loading, PageHeader, Tabs } from '../../components/ui'
import { api } from '../../lib/api'
import { useFilters } from '../../lib/filters'
import { useAgent, useBusiness, useUser } from '../../lib/queries'
import type { OpeningHours } from '../../lib/types'
import { AdvancedForm, BusinessForm, GeneralForm, KnowledgeForm, LanguageForm } from './AgentForms'
import { FaqsPanel } from './FaqsPanel'
import { HoursForm } from './HoursForm'
import { ServicesPanel } from './ServicesPanel'

export default function SettingsPage() {
  const { params, change } = useFilters()
  const user = useUser()
  const business = useBusiness()
  const agent = useAgent()
  const hours = useQuery({ queryKey: ['hours'], queryFn: () => api.get<OpeningHours[]>('/business/hours') })

  const requested = params.get('tab') ?? ''
  const failed = [user, business, agent, hours].find((query) => query.isError && !query.data)
  if (failed?.error) return <ErrorState error={failed.error} retry={() => void failed.refetch()} />
  if (!user.data || !business.data || !agent.data || !hours.data) return <Loading />

  const canEdit = user.data.role === 'owner'
  const languages = agent.data.kiswahili_enabled ? 'English + Kiswahili' : 'English'
  const openDays = new Set(hours.data.map((h) => h.weekday)).size
  const tabs: Record<string, { label: string; about: string; icon: LucideIcon; content: ReactNode }> = {
    general: {
      label: 'General',
      about: 'Name, greeting and team phone',
      icon: Sparkles,
      content: <GeneralForm agent={agent.data} business={business.data} />,
    },
    business: { label: 'Business', about: business.data.name, icon: Building2, content: <BusinessForm business={business.data} /> },
    knowledge: { label: 'Knowledge', about: 'What the agent can tell callers', icon: BookOpen, content: <KnowledgeForm agent={agent.data} /> },
    services: {
      label: 'Services',
      about: 'What callers can book, with prices',
      icon: Tag,
      content: <ServicesPanel currency={business.data.currency} canEdit={canEdit} />,
    },
    faqs: { label: 'FAQs', about: 'Answers to common questions', icon: CircleQuestionMark, content: <FaqsPanel canEdit={canEdit} /> },
    hours: {
      label: 'Opening hours',
      about: openDays ? `Open ${openDays} ${openDays === 1 ? 'day' : 'days'} a week` : 'Not set yet',
      icon: Clock,
      content: <HoursForm saved={hours.data} />,
    },
    language: { label: 'Language & voice', about: languages, icon: Languages, content: <LanguageForm agent={agent.data} /> },
    advanced: { label: 'Advanced', about: 'Booking rules, and call and booking alerts', icon: Bell, content: <AdvancedForm business={business.data} /> },
  }
  const chosen = Object.hasOwn(tabs, requested)
  const current = chosen ? requested : 'general'

  const labels = Object.fromEntries(Object.entries(tabs).map(([key, { label }]) => [key, label]))
  const online = agent.data.enabled && business.data.twilio_number !== null

  return (
    <>
      <PageHeader title="Agent Settings" subtitle="How the agent speaks, what it knows and what it can book.">
        <span className={chosen ? '' : 'max-lg:hidden'}>
          <Badge tone={online ? 'good' : 'plain'}>{online ? 'Online' : 'Offline'}</Badge>
        </span>
      </PageHeader>
      {!canEdit && (
        <p className="mb-4 rounded-lg bg-amber-50 p-3 text-sm text-amber-900">Only the owner can change these settings. You can read them.</p>
      )}
      {/* Small screens show this menu first and then one setting at a time. Larger ones show tabs. */}
      {chosen ? (
        <Link to="/settings" className="mb-4 inline-flex min-h-10 items-center gap-1.5 text-sm font-semibold text-brand lg:hidden">
          <ArrowLeft className="size-4" aria-hidden /> All settings
        </Link>
      ) : (
        <div className="lg:hidden">
          <div className="rounded-3xl bg-night p-6 text-white">
            <p className="font-display text-3xl font-medium">{agent.data.agent_name}</p>
            <p className="text-sm">
              {online ? 'Answering calls' : 'Not answering calls'} · {languages}
            </p>
          </div>
          <nav aria-label="Settings" className="mt-4 space-y-3">
            {Object.entries(tabs).map(([key, { label, about, icon: Icon }]) => (
              <Link key={key} to={`?tab=${key}`} className="flex items-center gap-4 rounded-2xl border border-line bg-white p-4 hover:bg-canvas">
                <Icon className="size-5 shrink-0 text-teal" aria-hidden />
                <span className="min-w-0 flex-1">
                  <span className="block font-semibold">{label}</span>
                  <span className="block truncate text-sm text-muted">{about}</span>
                </span>
                <ChevronRight className="size-4 shrink-0 text-muted" aria-hidden />
              </Link>
            ))}
          </nav>
        </div>
      )}
      <Card className={chosen ? '' : 'max-lg:hidden'}>
        <div className="max-lg:hidden">
          <Tabs label="Settings" tabs={labels} current={current} onChange={(tab) => change({ tab })} />
        </div>
        {/* Every tab stays mounted, so looking at another one does not lose what was typed. */}
        {Object.entries(tabs).map(([key, { label, content }]) => (
          <section key={key} hidden={key !== current} aria-label={label} className="max-w-2xl">
            <h2 className="mb-5 text-2xl font-semibold">{label}</h2>
            <fieldset disabled={!canEdit}>{content}</fieldset>
          </section>
        ))}
      </Card>
    </>
  )
}
