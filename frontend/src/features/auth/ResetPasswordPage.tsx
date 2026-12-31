import { useMutation } from '@tanstack/react-query'
import type { SubmitEvent } from 'react'
import { Link, useLocation } from 'react-router'
import { Button, FormError } from '../../components/ui'
import { api } from '../../lib/api'
import { AuthLayout, Input, linkStyle } from './AuthLayout'

/** Opened from the link in the email. What follows "#" in the address is the token. */
export function ResetPasswordPage() {
  const token = useLocation().hash.slice(1)
  const submit = useMutation({ mutationFn: (password: string) => api.resetPassword(token, password) })
  const onSubmit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    submit.mutate(String(new FormData(event.currentTarget).get('password')))
  }

  if (submit.isSuccess || !token) {
    return (
      <AuthLayout>
        <h1 className="text-4xl leading-tight font-semibold">{token ? 'Password changed' : 'This link is not complete'}</h1>
        <p role="status" className="py-4 text-sm text-slate-600">
          {token
            ? 'Every device was signed out. Sign in with your new password.'
            : 'Open the whole link from the email, or ask for a new one on the sign-in page.'}
        </p>
        <Link to="/" replace className={linkStyle}>
          Go to sign in
        </Link>
      </AuthLayout>
    )
  }
  return (
    <AuthLayout>
      <form onSubmit={onSubmit} className="space-y-4">
        <h1 className="pb-2 text-4xl leading-tight font-semibold">Choose a new password</h1>
        <Input
          label="New password"
          name="password"
          type="password"
          autoComplete="new-password"
          minLength={8}
          maxLength={128}
          hint="At least 8 characters."
        />
        <FormError error={submit.error} />
        <Button type="submit" className="w-full" loading={submit.isPending}>
          Change password
        </Button>
        <Link to="/" replace className={linkStyle}>
          Back to sign in
        </Link>
      </form>
    </AuthLayout>
  )
}
