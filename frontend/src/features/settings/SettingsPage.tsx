import { useQuery } from '@tanstack/react-query'
import type { ReactNode } from 'react'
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

  const labels = Object.fromEntries(Object.entries(tabs).map(([key, [label]]) => [key, label]))
  const online = agent.data.enabled && business.data.twilio_number !== null

  return (
    <>
      <PageHeader title="Agent Settings" subtitle="How the agent speaks, what it knows and what it can book.">
        <Badge tone={online ? 'good' : 'plain'}>{online ? 'Online' : 'Offline'}</Badge>
      </PageHeader>
      {!canEdit && (
        <p className="mb-4 rounded-lg bg-amber-50 p-3 text-sm text-amber-900">Only the owner can change these settings. You can read them.</p>
      )}
      <Card>
        <Tabs label="Settings" tabs={labels} current={current} onChange={(tab) => change({ tab })} />
        {/* Every tab stays mounted, so looking at another one does not lose what was typed. */}
        {Object.entries(tabs).map(([key, [label, content]]) => (
          <section key={key} hidden={key !== current} aria-label={label} className="max-w-2xl">
            <h2 className="mb-4 text-lg font-bold">{label}</h2>
            <fieldset disabled={!canEdit}>{content}</fieldset>
          </section>
        ))}
      </Card>
    </>
  )
}
