import { useMutation, useQuery } from '@tanstack/react-query'
import { Phone, PhoneOff, Send } from 'lucide-react'
import { type SubmitEvent, useEffect, useState } from 'react'
import { Link } from 'react-router'
import { Badge, Button, Card, ConfirmDialog, EmptyState, ErrorState, inputStyle, Loading, PageHeader, Tabs } from '../../components/ui'
import { api } from '../../lib/api'
import { callerName, dateTime, duration, LANGUAGES } from '../../lib/format'
import { useBusiness, useDashboard } from '../../lib/queries'
import type { Call, CallDetail } from '../../lib/types'
import { ActionList } from './ActionList'
import { Transcript } from './Transcript'

function useSecondsSince(iso: string) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [])
  return (now - Date.parse(iso)) / 1000
}

function Timer({ since }: { since: string }) {
  return <span className="tabular-nums">{duration(useSecondsSince(since))}</span>
}

/** Listening in is not possible, because the backend gets text and no audio. Typing a line is. */
function SayForm({ callId }: { callId: string }) {
  const [text, setText] = useState('')
  const say = useMutation({
    mutationFn: () => api.post(`/calls/${callId}/say`, { text }),
    onSuccess: () => setText(''),
  })
  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (text.trim()) say.mutate()
  }
  return (
    <form onSubmit={submit} className="mt-4 border-t border-line pt-4">
      <label htmlFor="say" className="text-sm font-medium">
        Say something to the caller
      </label>
      <div className="mt-1.5 flex gap-2">
        <input
          id="say"
          className={inputStyle}
          value={text}
          onChange={(event) => setText(event.target.value)}
          maxLength={300}
          autoComplete="off"
          placeholder="The agent stops and speaks this line"
        />
        <Button type="submit" loading={say.isPending} disabled={!text.trim()}>
          {!say.isPending && <Send className="size-4" aria-hidden />} Say
        </Button>
      </div>
      {say.error && (
        <p role="alert" className="mt-2 text-sm text-red-700">
          {say.error.message}
        </p>
      )}
    </form>
  )
}

function CallInfo({ call }: { call: Call }) {
  const { data: business } = useBusiness()
  const facts = [
    ['Name', call.customer?.name || 'Not known yet'],
    ['Number', call.from_number],
    ['Email', call.customer?.email || 'Not known yet'],
    ['Started', dateTime(call.started_at, business?.timezone)],
    ['Language', LANGUAGES[call.language]],
  ]
  return (
    <>
      <dl className="space-y-3 text-sm">
        {facts.map(([label, value]) => (
          <div key={label} className="flex justify-between gap-4">
            <dt className="text-muted">{label}</dt>
            <dd className="min-w-0 text-right font-medium break-words">{value}</dd>
          </div>
        ))}
      </dl>
      {call.customer && (
        <Link to={`/customers/${call.customer.id}`} className="mt-4 inline-block text-sm font-semibold text-brand">
          Open customer
        </Link>
      )}
    </>
  )
}

const VIEWS = { conversation: 'Conversation', info: 'Call info', actions: 'Actions' }

function LiveCall({ call }: { call: Call }) {
  const [view, setView] = useState<keyof typeof VIEWS>('conversation')
  const [ending, setEnding] = useState(false)
  const detail = useQuery({
    queryKey: ['call', call.id],
    queryFn: () => api.get<CallDetail>(`/calls/${call.id}`),
  })
  const { refetch } = detail
  const lastLine = detail.data?.messages.at(-1)?.id
  useEffect(() => {
    // No event reports an action, but the agent speaks after each one.
    if (view === 'actions') void refetch()
  }, [view, lastLine, refetch])
  const end = useMutation({
    mutationFn: () => api.post(`/calls/${call.id}/end`),
    onSuccess: () => setEnding(false),
  })
  return (
    <div className="grid items-start gap-4 lg:grid-cols-[18rem_1fr]">
      <Card className="text-center">
        <span className="mx-auto grid size-24 place-items-center rounded-full border-4 border-teal text-teal">
          <Phone className="size-9" aria-hidden />
        </span>
        <p className="mt-4 text-3xl font-bold">
          <Timer since={call.started_at} />
        </p>
        <p className="text-sm text-muted">In progress</p>
        <dl className="my-5 space-y-3 border-y border-line py-4 text-left text-sm">
          <div>
            <dt className="text-muted">Caller</dt>
            <dd className="font-semibold">{callerName(call)}</dd>
            {call.customer?.name && <dd>{call.from_number}</dd>}
          </div>
          <div>
            <dt className="text-muted">Language</dt>
            <dd className="font-semibold">{LANGUAGES[call.language]}</dd>
          </div>
        </dl>
        <Button kind="danger" className="w-full" loading={end.isPending} onClick={() => setEnding(true)}>
          <PhoneOff className="size-4" aria-hidden /> End call
        </Button>
      </Card>
      <Card>
        <Tabs label="Show" tabs={VIEWS} current={view} onChange={setView} />
        {detail.isPending ? (
          <Loading />
        ) : detail.isError ? (
          <ErrorState error={detail.error} retry={detail.refetch} />
        ) : view === 'info' ? (
          <CallInfo call={call} />
        ) : view === 'conversation' ? (
          <Transcript messages={detail.data.messages} live />
        ) : detail.data.actions.length ? (
          <ActionList actions={detail.data.actions} />
        ) : (
          <p className="py-8 text-center text-sm text-muted">What the agent does during the call, such as booking, appears here.</p>
        )}
        <SayForm callId={call.id} />
      </Card>
      {ending && (
        <ConfirmDialog
          title="End this call?"
          action="End call"
          busy={end.isPending}
          error={end.error}
          onConfirm={() => end.mutate()}
          onClose={() => {
            setEnding(false)
            end.reset()
          }}
        >
          The caller is cut off straight away, without a goodbye.
        </ConfirmDialog>
      )}
    </div>
  )
}

export default function LiveCallsPage() {
  const { data, isPending, isError, error, refetch } = useDashboard()
  const [chosen, setChosen] = useState<string>()
  const calls = data?.live_calls ?? []
  const current = calls.find((call) => call.id === chosen) ?? calls[0]

  return (
    <>
      <PageHeader title="Live Calls" subtitle="Follow active calls as they happen.">
        <Badge tone={calls.length ? 'good' : 'plain'}>{calls.length} live</Badge>
      </PageHeader>
      {isPending ? (
        <Loading />
      ) : isError ? (
        <ErrorState error={error} retry={refetch} />
      ) : !current ? (
        <Card>
          <EmptyState icon={Phone} title="No calls right now">
            {data.agent_online
              ? 'When someone calls, the conversation appears here by itself.'
              : 'The agent is offline, so callers cannot reach it yet.'}
          </EmptyState>
        </Card>
      ) : (
        <>
          {calls.length > 1 && (
            <div role="group" aria-label="Active calls" className="mb-4 flex flex-wrap gap-2">
              {calls.map((call) => (
                <Button key={call.id} kind={call === current ? 'primary' : 'secondary'} aria-pressed={call === current} onClick={() => setChosen(call.id)}>
                  {callerName(call)} <Timer since={call.started_at} />
                </Button>
              ))}
            </div>
          )}
          <LiveCall key={current.id} call={current} />
        </>
      )}
    </>
  )
}
