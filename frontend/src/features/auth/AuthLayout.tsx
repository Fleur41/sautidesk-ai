import type { ComponentProps, ReactNode } from 'react'
import { Field, inputStyle } from '../../components/ui'

export function Input({ label, hint, ...props }: ComponentProps<'input'> & { label: string; hint?: string }) {
  return (
    <Field label={label} hint={hint}>
      <input className={inputStyle} required {...props} />
    </Field>
  )
}

export const linkStyle = 'flex min-h-10 w-full items-center justify-center text-sm font-semibold text-brand'

/** The frame around every page that does not need an account. */
export function AuthLayout({ children }: { children: ReactNode }) {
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
        <div className="w-full max-w-sm">
          <img src="/logo.svg" alt="SautiDesk AI" className="mb-4 size-12 lg:hidden" />
          {children}
        </div>
      </main>
    </div>
  )
}
