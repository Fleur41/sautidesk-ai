import { useMutation, useQuery } from '@tanstack/react-query'
import { CircleQuestionMark, Plus } from 'lucide-react'
import { type SubmitEvent, useState } from 'react'
import { Button, ConfirmDialog, Dialog, EmptyState, ErrorState, Field, FormError, inputStyle, Loading } from '../../components/ui'
import { api } from '../../lib/api'
import { useRefresh } from '../../lib/queries'
import type { Faq } from '../../lib/types'

function FaqDialog({ faq, onClose }: { faq?: Faq; onClose: () => void }) {
  const refresh = useRefresh()
  const save = useMutation({
    mutationFn: (form: FormData) => {
      const body = Object.fromEntries(form)
      return faq ? api.put(`/business/faqs/${faq.id}`, body) : api.post('/business/faqs', body)
    },
    onSuccess: async () => {
      await refresh('faqs')
      onClose()
    },
  })
  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    save.mutate(new FormData(event.currentTarget))
  }
  return (
    <Dialog title={faq ? 'Edit question' : 'Add question'} onClose={onClose}>
      <form onSubmit={submit} className="space-y-4">
        <Field label="Question">
          <input name="question" className={inputStyle} required maxLength={300} defaultValue={faq?.question} />
        </Field>
        <Field label="Answer" hint="Short answers sound best on the phone.">
          <textarea name="answer" className={`${inputStyle} py-2`} rows={4} required maxLength={2000} defaultValue={faq?.answer} />
        </Field>
        <FormError error={save.error} />
        <Button type="submit" className="w-full" loading={save.isPending}>
          {faq ? 'Save changes' : 'Add question'}
        </Button>
      </form>
    </Dialog>
  )
}

export function FaqsPanel({ canEdit }: { canEdit: boolean }) {
  const [editing, setEditing] = useState<Faq | 'new' | null>(null)
  const [deleting, setDeleting] = useState<Faq | null>(null)
  const refresh = useRefresh()
  const { data, isPending, isError, error, refetch } = useQuery({
    queryKey: ['faqs'],
    queryFn: () => api.get<Faq[]>('/business/faqs'),
  })
  const remove = useMutation({
    mutationFn: (faq: Faq) => api.delete(`/business/faqs/${faq.id}`),
    onSuccess: async () => {
      await refresh('faqs')
      setDeleting(null)
    },
  })
  if (isPending) return <Loading />
  if (isError) return <ErrorState error={error} retry={refetch} />
  return (
    <>
      <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
        <p className="text-sm text-muted">Questions callers often ask, with your answers.</p>
        {canEdit && (
          <Button onClick={() => setEditing('new')}>
            <Plus className="size-4" aria-hidden /> Add question
          </Button>
        )}
      </div>
      {data.length === 0 ? (
        <EmptyState icon={CircleQuestionMark} title="No questions yet">
          Add the ones your team answers every day.
        </EmptyState>
      ) : (
        <ul className="divide-y divide-line">
          {data.map((faq) => (
            <li key={faq.id} className="flex flex-wrap items-start justify-between gap-3 py-3 text-sm">
              <div className="min-w-0 flex-1 break-words">
                <p className="font-semibold">{faq.question}</p>
                <p className="whitespace-pre-wrap text-muted">{faq.answer}</p>
              </div>
              {canEdit && (
                <div className="flex gap-2">
                  <Button kind="secondary" aria-label={`Edit: ${faq.question}`} onClick={() => setEditing(faq)}>
                    Edit
                  </Button>
                  <Button kind="secondary" aria-label={`Delete: ${faq.question}`} onClick={() => setDeleting(faq)}>
                    Delete
                  </Button>
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      {editing && <FaqDialog faq={editing === 'new' ? undefined : editing} onClose={() => setEditing(null)} />}
      {deleting && (
        <ConfirmDialog
          title="Delete this question?"
          action="Delete question"
          busy={remove.isPending}
          error={remove.error}
          onConfirm={() => remove.mutate(deleting)}
          onClose={() => {
            remove.reset()
            setDeleting(null)
          }}
        >
          “{deleting.question}” The agent stops using this answer from the next call.
        </ConfirmDialog>
      )}
    </>
  )
}
