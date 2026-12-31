import { useMutation } from '@tanstack/react-query'
import { type SubmitEvent, useState } from 'react'
import { Button, FormError } from '../../components/ui'
import { api } from '../../lib/api'
import { AuthLayout, Input, linkStyle } from './AuthLayout'

type Mode = 'sign-in' | 'create' | 'forgot'

const TEXT: Record<Mode, { title: string; button: string }> = {
  'sign-in': { title: 'Welcome back', button: 'Sign in' },
  create: { title: 'Create your account', button: 'Create account' },
  forgot: { title: 'Forgot your password?', button: 'Send the link' },
}

export function AuthPage() {
  const [mode, setMode] = useState<Mode>('sign-in')
  const creating = mode === 'create'
  const submit = useMutation({
    mutationFn: (form: FormData) => {
      const value = (name: string) => String(form.get(name) ?? '')
      const [email, password] = [value('email').trim(), value('password')]
      if (mode === 'forgot') return api.forgotPassword(email)
      return creating
        ? api.register({ email, password, full_name: value('name'), business_name: value('business') })
        : api.login(email, password)
    },
  })
  const onSubmit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    submit.mutate(new FormData(event.currentTarget))
  }
  const show = (next: Mode) => () => {
    setMode(next)
    submit.reset()
  }

  return (
    <AuthLayout>
      <form onSubmit={onSubmit} className="space-y-4">
        <h1 className="pb-2 text-4xl leading-tight font-semibold">{TEXT[mode].title}</h1>
        {mode === 'forgot' && (
          <p className="text-sm text-slate-600">We will email you a link to choose a new one.</p>
        )}
        {creating && (
          <>
            <Input label="Your name" name="name" autoComplete="name" maxLength={120} />
            <Input label="Business name" name="business" autoComplete="organization" maxLength={120} />
          </>
        )}
        <Input label="Email" name="email" type="email" autoComplete="email" />
        {mode !== 'forgot' && (
          <Input
            label="Password"
            name="password"
            type="password"
            autoComplete={creating ? 'new-password' : 'current-password'}
            minLength={creating ? 8 : undefined}
            maxLength={128}
            hint={creating ? 'At least 8 characters.' : undefined}
          />
        )}
        <FormError error={submit.error} />
        {mode === 'forgot' && submit.isSuccess && (
          <p role="status" className="rounded-lg bg-emerald-50 p-3 text-sm text-emerald-800">
            If that email has an account, a link is on its way. It works for 30 minutes. Check your spam folder too.
          </p>
        )}
        <Button type="submit" className="w-full" loading={submit.isPending}>
          {TEXT[mode].button}
        </Button>
        <div>
          {mode === 'sign-in' && (
            <button type="button" className={linkStyle} onClick={show('forgot')}>
              Forgot your password?
            </button>
          )}
          <button type="button" className={linkStyle} onClick={show(mode === 'sign-in' ? 'create' : 'sign-in')}>
            {mode === 'sign-in' ? 'Create a business account' : creating ? 'I already have an account' : 'Back to sign in'}
          </button>
        </div>
      </form>
    </AuthLayout>
  )
}
