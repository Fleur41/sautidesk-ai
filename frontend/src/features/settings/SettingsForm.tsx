import { useMutation, useQueryClient } from '@tanstack/react-query'
import { type ReactNode, type SubmitEvent, useState } from 'react'
import { Button, FormError } from '../../components/ui'
import { api } from '../../lib/api'
import { useRefresh } from '../../lib/queries'

export function SaveBar({ dirty, saving, saved, error }: { dirty: boolean; saving: boolean; saved: boolean; error: Error | null }) {
  return (
    <div className="mt-6 space-y-3 border-t border-line pt-4">
      <FormError error={error} />
      <div className="flex items-center gap-3">
        <Button type="submit" loading={saving} disabled={!dirty}>
          Save changes
        </Button>
        <span role="status" className="text-sm text-muted">
          {dirty ? 'Not saved yet' : saved ? 'Saved. This applies from the next call.' : ''}
        </span>
      </div>
    </div>
  )
}

/** Edits some fields of one record, and sends only what was changed. */
export function SettingsForm<T extends object>({
  record,
  saved,
  children,
}: {
  record: 'agent' | 'business'
  saved: T
  children: (values: T, set: (changes: Partial<T>) => void) => ReactNode
}) {
  const [changes, setChanges] = useState<Partial<T>>({})
  const client = useQueryClient()
  const refresh = useRefresh()
  const save = useMutation({
    mutationFn: () => api.patch<T>(`/${record}`, changes),
    onSuccess: (result) => {
      client.setQueryData([record], result)
      setChanges({})
      void refresh('dashboard', 'appointments')
    },
  })
  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    save.mutate()
  }
  return (
    <form onSubmit={submit}>
      <fieldset disabled={save.isPending} className="space-y-5">
        {children({ ...saved, ...changes }, (next) => setChanges((current) => ({ ...current, ...next })))}
      </fieldset>
      <SaveBar dirty={Object.keys(changes).length > 0} saving={save.isPending} saved={save.isSuccess} error={save.error} />
    </form>
  )
}
