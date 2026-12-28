import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, CircleCheck, CircleX, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { Button, buttonStyle, Card, ConfirmDialog, ErrorState, Loading, PageHeader } from '../../components/ui'
import { api } from '../../lib/api'
import { callerName, dateTime, duration, LANGUAGES, words } from '../../lib/format'
import { useBusiness, useUser } from '../../lib/queries'
import type { CallDetail } from '../../lib/types'
import { CallBadges } from './CallRow'
import { Transcript } from './Transcript'

export default function CallPage() {
  const { id = '' } = useParams()
  const navigate = useNavigate()
  const client = useQueryClient()
  const { data: user } = useUser()
  const { data: business } = useBusiness()
  const [deleting, setDeleting] = useState(false)
  const { data: call, isPending, isError, error, refetch } = useQuery({
    queryKey: ['call', id],
    queryFn: () => api.get<CallDetail>(`/calls/${encodeURIComponent(id)}`),
  })
  const remove = useMutation({
    mutationFn: () => api.delete(`/calls/${id}`),
    onSuccess: async () => {
      await navigate('/calls', { replace: true })
      client.removeQueries({ queryKey: ['call', id] })
      void client.invalidateQueries({ queryKey: ['calls'] })
    },
  })

  if (isPending) return <Loading />
  if (isError) return <ErrorState error={error} retry={refetch} />
  const live = call.ended_at === null
  const facts = [
    ['Number', call.from_number],
    ['Started', dateTime(call.started_at, business?.timezone)],
    ['Length', call.duration_seconds === null ? 'In progress' : duration(call.duration_seconds)],
    ['Language', LANGUAGES[call.language]],
  ]
  return (
    <>
      <Link to="/calls" className="mb-4 inline-flex items-center gap-1.5 text-sm font-semibold text-brand">
        <ArrowLeft className="size-4" aria-hidden /> Call History
      </Link>
      <PageHeader title={callerName(call)} subtitle={dateTime(call.started_at, business?.timezone)}>
        {live ? (
          <Link to="/live" className={buttonStyle()}>
            Follow live
          </Link>
        ) : (
          user?.role === 'owner' && (
            <Button kind="secondary" onClick={() => setDeleting(true)}>
              <Trash2 className="size-4" aria-hidden /> Delete call
            </Button>
          )
        )}
      </PageHeader>
      <div className="grid items-start gap-4 lg:grid-cols-[20rem_1fr]">
        <div className="space-y-4">
          <Card>
            <CallBadges call={call} />
            {call.summary && <p className="mt-3 text-sm">{call.summary}</p>}
            {call.escalation_reason && (
              <p className="mt-3 rounded-lg bg-amber-50 p-3 text-sm text-amber-900">{call.escalation_reason}</p>
            )}
            <dl className="mt-4 space-y-2 border-t border-line pt-4 text-sm">
              {facts.map(([label, value]) => (
                <div key={label} className="flex justify-between gap-4">
                  <dt className="text-muted">{label}</dt>
                  <dd className="text-right font-medium">{value}</dd>
                </div>
              ))}
            </dl>
          </Card>
          {call.actions.length > 0 && (
            <Card>
              <h2 className="mb-3 font-bold">What the agent did</h2>
              <ul className="space-y-2 text-sm">
                {call.actions.map((action) => {
                  const Icon = action.succeeded ? CircleCheck : CircleX
                  return (
                    <li key={action.id} className="flex items-center gap-2">
                      <Icon className={`size-4 shrink-0 ${action.succeeded ? 'text-emerald-600' : 'text-red-600'}`} aria-hidden />
                      {words(action.tool)}
                      {!action.succeeded && <span className="text-muted">(did not work)</span>}
                    </li>
                  )
                })}
              </ul>
            </Card>
          )}
        </div>
        <Card>
          <h2 className="mb-4 font-bold">Transcript</h2>
          <Transcript messages={call.messages} live={live} />
        </Card>
      </div>
      {deleting && (
        <ConfirmDialog
          title="Delete this call?"
          action="Delete call"
          busy={remove.isPending}
          error={remove.error}
          onConfirm={() => remove.mutate()}
          onClose={() => {
            setDeleting(false)
            remove.reset()
          }}
        >
          The transcript and summary are erased for good. Bookings made on the call are kept.
        </ConfirmDialog>
      )}
    </>
  )
}
