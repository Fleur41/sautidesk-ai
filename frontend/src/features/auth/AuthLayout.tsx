import { Eye, EyeClosed } from 'lucide-react'
import { type ComponentProps, type ReactNode, useId, useState } from 'react'
import { Field, inputStyle } from '../../components/ui'
import { Wave } from '../../components/Wave'

const EXAMPLE = [
  { caller: true, text: 'Habari, naweza kupata nafasi Jumatatu saa nne?' },
  { caller: false, text: 'Ndiyo, saa nne asubuhi iko wazi. Nikuwekee nafasi?' },
]

export function Input({ label, hint, ...props }: ComponentProps<'input'> & { label: string; hint?: string }) {
  return (
    <Field label={label} hint={hint}>
      <input className={inputStyle} required {...props} />
    </Field>
  )
}

/** A password box with an eye: closed while the password is hidden, open while it can be read. */
export function PasswordInput({ label, hint, ...props }: Omit<ComponentProps<'input'>, 'type'> & { label: string; hint?: string }) {
  const id = useId()
  const [visible, setVisible] = useState(false)
  const Icon = visible ? Eye : EyeClosed
  return (
    <div className="text-sm">
      <label htmlFor={id} className="mb-1.5 block font-medium">
        {label}
      </label>
      <div className="relative">
        {/* Edge adds an eye of its own, which would be a second one. */}
        <input
          id={id}
          type={visible ? 'text' : 'password'}
          name="password"
          className={`${inputStyle} pr-11 [&::-ms-reveal]:hidden`}
          aria-describedby={hint && `${id}-hint`}
          autoCapitalize="none"
          spellCheck={false}
          maxLength={128}
          required
          {...props}
        />
        <button
          type="button"
          aria-label={visible ? 'Hide password' : 'Show password'}
          className="absolute inset-y-0 right-0 flex w-11 items-center justify-center rounded-xl text-muted transition-colors hover:text-brand"
          onClick={() => setVisible(!visible)}
        >
          <Icon className="size-5" aria-hidden />
        </button>
      </div>
      {hint && (
        <span id={`${id}-hint`} className="mt-1 block text-xs text-muted">
          {hint}
        </span>
      )}
    </div>
  )
}

export const linkStyle = 'flex min-h-10 w-full items-center justify-center text-sm font-semibold text-brand'

/** The frame around every page that does not need an account. */
export function AuthLayout({ children }: { children: ReactNode }) {
  return (
    <div className="grid min-h-dvh lg:grid-cols-[1.15fr_1fr]">
      <aside className="hidden flex-col justify-between gap-8 overflow-hidden bg-night p-12 text-white lg:flex xl:px-16">
        <p className="flex items-center gap-3 font-display text-2xl font-semibold">
          <img src="/logo.svg" alt="" className="size-10" /> SautiDesk AI
        </p>
        <div>
          <p className="max-w-xl font-display text-5xl leading-[1.05] font-medium tracking-tight text-balance xl:text-6xl">
            More than answering calls. Getting things done.
          </p>
          <p className="mt-5 max-w-md text-lg text-slate-300">
            An AI receptionist that answers in English and Kiswahili, books appointments and keeps you informed.
          </p>
          <Wave bars={64} className="mt-8 h-20 justify-between gap-1" />
          <figure className="mt-8 max-w-lg">
            <ul className="space-y-2.5">
              {EXAMPLE.map(({ caller, text }) => (
                <li
                  key={text}
                  lang="sw"
                  className={`w-fit max-w-[85%] rounded-2xl px-4 py-2.5 ${caller ? 'rounded-bl-md bg-night-soft' : 'ml-auto rounded-br-md bg-voice text-night'}`}
                >
                  {text}
                </li>
              ))}
            </ul>
            <figcaption className="mt-3 text-sm text-slate-400">An example call</figcaption>
          </figure>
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
