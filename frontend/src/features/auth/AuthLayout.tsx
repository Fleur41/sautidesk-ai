import type { ComponentProps, ReactNode } from 'react'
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
