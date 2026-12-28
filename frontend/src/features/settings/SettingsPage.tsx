import { useQuery } from '@tanstack/react-query'
import { type ReactNode, useEffect, useRef } from 'react'
import { Card, ErrorState, Loading, PageHeader } from '../../components/ui'
import { api } from '../../lib/api'
import { useFilters } from '../../lib/filters'
import { useBusiness, useUser } from '../../lib/queries'
import type { Agent, OpeningHours } from '../../lib/types'
import { AdvancedForm, BusinessForm, GeneralForm, KnowledgeForm, LanguageForm } from './AgentForms'
import { FaqsPanel } from './FaqsPanel'
import { HoursForm } from './HoursForm'
import { ServicesPanel } from './ServicesPanel'

export default function SettingsPage() {
  const { params, change } = useFilters()
  const user = useUser()
  const business = useBusiness()
  const agent = useQuery({ queryKey: ['agent'], queryFn: () => api.get<Agent>('/agent') })
  const hours = useQuery({ queryKey: ['hours'], queryFn: () => api.get<OpeningHours[]>('/business/hours') })

  const nav = useRef<HTMLElement>(null)
  const ready = !!(user.data && business.data && agent.data && hours.data)
  const requested = params.get('tab') ?? ''
  useEffect(() => {
    // On a phone the tabs scroll sideways, so bring the chosen one into view.
    nav.current?.querySelector('[aria-current]')?.scrollIntoView?.({ block: 'nearest', inline: 'center' })
  }, [ready, requested])

  const failed = [user, business, agent, hours].find((query) => query.isError && !query.data)
  if (failed?.error) return <ErrorState error={failed.error} retry={() => void failed.refetch()} />
  if (!user.data || !business.data || !agent.data || !hours.data) return <Loading />

  const canEdit = user.data.role === 'owner'
  const tabs: Record<string, [string, ReactNode]> = {
    general: ['General', <GeneralForm agent={agent.data} business={business.data} />],
    business: ['Business', <BusinessForm business={business.data} />],
    knowledge: ['Knowledge', <KnowledgeForm agent={agent.data} />],
    services: ['Services', <ServicesPanel currency={business.data.currency} canEdit={canEdit} />],
    faqs: ['FAQs', <FaqsPanel canEdit={canEdit} />],
    hours: ['Opening hours', <HoursForm saved={hours.data} />],
    language: ['Language & voice', <LanguageForm agent={agent.data} />],
    advanced: ['Advanced', <AdvancedForm business={business.data} />],
  }
  const current = Object.hasOwn(tabs, requested) ? requested : 'general'

  return (
    <>
      <PageHeader title="Agent Settings" subtitle="How the agent speaks, what it knows and what it can book." />
      {!canEdit && (
        <p className="mb-4 rounded-lg bg-amber-50 p-3 text-sm text-amber-900">Only the owner can change these settings. You can read them.</p>
      )}
      <div className="grid items-start gap-4 lg:grid-cols-[13rem_1fr]">
        <nav ref={nav} aria-label="Settings" className="flex gap-1 overflow-x-auto rounded-2xl border border-line bg-white p-2 lg:flex-col">
          {Object.entries(tabs).map(([key, [label]]) => (
            <button
              key={key}
              type="button"
              aria-current={key === current ? 'page' : undefined}
              onClick={() => change({ tab: key })}
              className={`min-h-10 shrink-0 rounded-lg px-3 text-left text-sm font-medium ${key === current ? 'bg-blue-50 text-brand-dark' : 'text-muted hover:bg-canvas'}`}
            >
              {label}
            </button>
          ))}
        </nav>
        <Card>
          {/* Every tab stays mounted, so looking at another one does not lose what was typed. */}
          {Object.entries(tabs).map(([key, [label, content]]) => (
            <section key={key} hidden={key !== current} aria-label={label} className="max-w-2xl">
              <h2 className="mb-4 text-lg font-bold">{label}</h2>
              <fieldset disabled={!canEdit}>{content}</fieldset>
            </section>
          ))}
        </Card>
      </div>
    </>
  )
}
