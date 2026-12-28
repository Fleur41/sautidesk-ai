import { useMutation } from '@tanstack/react-query'
import { type ComponentProps, type SubmitEvent, useState } from 'react'
import { Button, inputStyle } from '../../components/ui'
import { api } from '../../lib/api'

function Field({ label, hint, ...props }: ComponentProps<'input'> & { label: string; hint?: string }) {
  return (
    <label className="block text-sm font-medium">
      {label}
      <input className={`${inputStyle} mt-1.5`} required {...props} />
      {hint && <span className="mt-1 block text-xs font-normal text-muted">{hint}</span>}
    </label>
  )
}

export function AuthPage() {
  const [creating, setCreating] = useState(false)
  const submit = useMutation({
    mutationFn: (form: FormData) => {
      const value = (name: string) => String(form.get(name) ?? '')
      const [email, password] = [value('email').trim(), value('password')]
      return creating
        ? api.register({ email, password, full_name: value('name'), business_name: value('business') })
        : api.login(email, password)
    },
  })
  const onSubmit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    submit.mutate(new FormData(event.currentTarget))
  }

  return (
    <div className="grid min-h-dvh lg:grid-cols-2">
      <aside className="hidden flex-col justify-between bg-navy p-12 text-white lg:flex">
        <p className="flex items-center gap-3 text-xl font-bold">
          <img src="/logo.svg" alt="" className="size-10" /> SautiDesk AI
        </p>
        <div className="max-w-md">
          <p className="text-4xl leading-tight font-bold">More than answering calls. Getting things done.</p>
          <p className="mt-4 text-slate-300">
            An AI receptionist that answers in English and Kiswahili, books appointments and keeps you informed.
          </p>
        </div>
        <p className="text-sm text-slate-400">Your front desk, always switched on.</p>
      </aside>
      <main className="flex items-center justify-center p-6">
        <form onSubmit={onSubmit} className="w-full max-w-sm space-y-4">
          <img src="/logo.svg" alt="SautiDesk AI" className="size-12 lg:hidden" />
          <h1 className="pb-2 text-2xl font-bold">{creating ? 'Create your account' : 'Welcome back'}</h1>
          {creating && (
            <>
              <Field label="Your name" name="name" autoComplete="name" maxLength={120} />
              <Field label="Business name" name="business" autoComplete="organization" maxLength={120} />
            </>
          )}
          <Field label="Email" name="email" type="email" autoComplete="email" />
          <Field
            label="Password"
            name="password"
            type="password"
            autoComplete={creating ? 'new-password' : 'current-password'}
            minLength={creating ? 8 : undefined}
            maxLength={128}
            hint={creating ? 'At least 8 characters.' : undefined}
          />
          {submit.error && (
            <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red-700">
              {submit.error.message}
            </p>
          )}
          <Button type="submit" className="w-full" loading={submit.isPending}>
            {creating ? 'Create account' : 'Sign in'}
          </Button>
          <button
            type="button"
            className="min-h-10 w-full text-sm font-semibold text-brand"
            onClick={() => {
              setCreating(!creating)
              submit.reset()
            }}
          >
            {creating ? 'I already have an account' : 'Create a business account'}
          </button>
        </form>
      </main>
    </div>
  )
}
