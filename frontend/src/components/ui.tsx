import { LoaderCircle, Search, TriangleAlert, X, type LucideIcon } from 'lucide-react'
import { type ComponentProps, type ReactNode, useEffect, useId, useLayoutEffect, useRef, useState } from 'react'
import { initialsOf } from '../lib/format'

export function Card({ className = '', ...props }: ComponentProps<'section'>) {
  return (
    <section
      className={`rounded-2xl border border-line bg-white p-5 sm:p-6 ${className}`}
      {...props}
    />
  )
}

export function PageHeader({ title, subtitle, children }: { title: string; subtitle: string; children?: ReactNode }) {
  return (
    <header className="mb-7 flex flex-wrap items-end justify-between gap-4">
      <div>
        <h1 className="text-3xl leading-tight font-semibold sm:text-4xl">{title}</h1>
        <p className="mt-1.5 text-muted">{subtitle}</p>
      </div>
      {children}
    </header>
  )
}

const BUTTONS = {
  primary: 'bg-brand text-white hover:bg-brand-dark',
  secondary: 'border border-line bg-white text-ink hover:bg-canvas',
  danger: 'bg-red-600 text-white hover:bg-red-700',
  voice: 'bg-voice text-night hover:bg-white',
}
export const buttonStyle = (kind: keyof typeof BUTTONS = 'primary') =>
  `inline-flex min-h-10 items-center justify-center gap-2 rounded-full px-5 text-sm font-semibold whitespace-nowrap transition-colors disabled:opacity-60 ${BUTTONS[kind]}`

export function Button({
  kind = 'primary',
  loading = false,
  className = '',
  children,
  disabled,
  ...props
}: ComponentProps<'button'> & { kind?: keyof typeof BUTTONS; loading?: boolean }) {
  return (
    <button
      type="button"
      className={`${buttonStyle(kind)} ${className}`}
      disabled={disabled || loading}
      aria-busy={loading}
      {...props}
    >
      {loading && <LoaderCircle className="size-4 animate-spin" aria-hidden />}
      {children}
    </button>
  )
}

export const inputStyle =
  'min-h-10 w-full rounded-xl border border-line bg-white px-3.5 text-sm transition-colors placeholder:text-muted hover:border-muted/50'

/** Reports what was typed after a short pause, so each key press does not start a search. */
export function SearchBox({ label, value, onChange }: { label: string; value: string; onChange: (value: string) => void }) {
  const [typed, setTyped] = useState(value)
  useEffect(() => setTyped(value), [value])
  useEffect(() => {
    if (typed === value) return
    const timer = setTimeout(() => onChange(typed), 300)
    return () => clearTimeout(timer)
  })
  return (
    <label className="relative block">
      <span className="sr-only">{label}</span>
      <Search className="absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted" aria-hidden />
      <input
        type="search"
        className={`${inputStyle} pl-9`}
        placeholder={label}
        maxLength={100}
        value={typed}
        onChange={(event) => setTyped(event.target.value)}
      />
    </label>
  )
}

/** Buttons that choose what is shown below them. They scroll sideways when they do not fit. */
export function Tabs<K extends string>({ label, tabs, current, onChange }: { label: string; tabs: Record<K, string>; current: K; onChange: (key: K) => void }) {
  const box = useRef<HTMLDivElement>(null)
  useEffect(() => {
    box.current?.querySelector('[aria-pressed=true]')?.scrollIntoView?.({ block: 'nearest', inline: 'center' })
  }, [current])
  return (
    <div ref={box} role="group" aria-label={label} className="mb-4 flex gap-1 overflow-x-auto border-b border-line pb-3">
      {(Object.entries(tabs) as [K, string][]).map(([key, name]) => (
        <button
          key={key}
          type="button"
          aria-pressed={key === current}
          onClick={() => onChange(key)}
          className={`min-h-9 shrink-0 rounded-full px-4 text-sm font-semibold transition-colors ${key === current ? 'bg-night text-white' : 'text-muted hover:bg-canvas hover:text-ink'}`}
        >
          {name}
        </button>
      ))}
    </div>
  )
}

const TONES = {
  good: 'bg-emerald-100 text-emerald-800',
  bad: 'bg-red-50 text-red-700',
  warn: 'bg-amber-50 text-amber-800',
  info: 'bg-slate-100 text-slate-700',
  plain: 'bg-slate-100 text-slate-700',
}
export type Tone = keyof typeof TONES

export function Badge({ tone = 'plain', children }: { tone?: Tone; children: ReactNode }) {
  return (
    <span className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-xs font-semibold whitespace-nowrap ${TONES[tone]}`}>
      <span className="size-1.5 rounded-full bg-current opacity-60" aria-hidden />
      {children}
    </span>
  )
}

/** Initials, or an icon for someone whose name is not known. */
export function Avatar({ name, icon: Icon, className = 'bg-teal-50 text-teal-dark' }: { name?: string | null; icon: LucideIcon; className?: string }) {
  return (
    <span className={`grid size-11 shrink-0 place-items-center rounded-full text-sm font-semibold uppercase ${className}`} aria-hidden>
      {name ? initialsOf(name) : <Icon className="size-4.5" />}
    </span>
  )
}

export function Loading({ label = 'Loading' }: { label?: string }) {
  return (
    <div role="status" className="flex items-center justify-center gap-2 py-12 text-sm text-muted">
      <LoaderCircle className="size-5 animate-spin" aria-hidden /> {label}…
    </div>
  )
}

export function ErrorState({ error, retry }: { error: Error; retry?: () => void }) {
  return (
    <div role="alert" className="flex flex-col items-center gap-3 py-10 text-center text-sm">
      <TriangleAlert className="size-7 text-red-600" aria-hidden />
      <p>{error.message}</p>
      {retry && (
        <Button kind="secondary" onClick={retry}>
          Try again
        </Button>
      )}
    </div>
  )
}

export function EmptyState({ icon: Icon, title, children }: { icon: LucideIcon; title: string; children?: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-2 px-4 py-12 text-center">
      <span className="mb-2 rounded-full bg-teal-50 p-4 text-teal-dark">
        <Icon className="size-6" aria-hidden />
      </span>
      <p className="font-display text-xl font-semibold">{title}</p>
      <div className="max-w-sm text-sm text-muted">{children}</div>
    </div>
  )
}

export function Pagination({ page, pageSize, total, onChange }: { page: number; pageSize: number; total: number; onChange: (page: number) => void }) {
  const pages = Math.max(1, Math.ceil(total / pageSize))
  return (
    <nav aria-label="Pages" className="flex items-center justify-between gap-3 border-t border-line pt-4 text-sm text-muted">
      <span>
        {total} in total · page {page} of {pages}
      </span>
      <span className="flex gap-2">
        <Button kind="secondary" disabled={page <= 1} onClick={() => onChange(page - 1)}>
          Previous
        </Button>
        <Button kind="secondary" disabled={page >= pages} onClick={() => onChange(page + 1)}>
          Next
        </Button>
      </span>
    </nav>
  )
}

/** The browser's own dialog keeps the focus inside it, and gives it back when it closes. */
export function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const titleId = useId()
  useLayoutEffect(() => {
    const element = dialog.current
    element?.showModal()
    return () => element?.close()
  }, [])
  return (
    <dialog
      ref={dialog}
      onClose={(event) => {
        if (!event.currentTarget.open) onClose()
      }}
      aria-labelledby={titleId}
      className="m-auto w-[min(32rem,calc(100vw-2rem))] rounded-3xl p-6 text-ink shadow-2xl backdrop:bg-night/60 sm:p-8"
    >
      <div className="mb-4 flex items-start justify-between gap-4">
        <h2 id={titleId} className="text-2xl font-semibold">
          {title}
        </h2>
        <button type="button" onClick={onClose} aria-label="Close" className="-m-1.5 rounded-lg p-1.5 text-muted hover:bg-canvas">
          <X className="size-5" aria-hidden />
        </button>
      </div>
      {children}
    </dialog>
  )
}

export function FormError({ error }: { error: Error | null }) {
  return error ? (
    <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red-700">
      {error.message}
    </p>
  ) : null
}

/** A label around one input, select or textarea. */
export function Field({ label, hint, children }: { label: string; hint?: string; children: ReactNode }) {
  return (
    <label className="block text-sm font-medium">
      <span className="mb-1.5 block">{label}</span>
      {children}
      {hint && <span className="mt-1 block text-xs font-normal text-muted">{hint}</span>}
    </label>
  )
}

export function Checkbox({ label, hint, ...props }: Omit<ComponentProps<'input'>, 'type'> & { label: string; hint?: string }) {
  return (
    <label className="flex cursor-pointer items-start gap-3 text-sm">
      <input type="checkbox" className="mt-0.5 size-4.5 shrink-0 accent-brand" {...props} />
      <span>
        <span className="font-medium">{label}</span>
        {hint && <span className="mt-0.5 block text-xs text-muted">{hint}</span>}
      </span>
    </label>
  )
}

/** Asks before something that cannot be undone. */
export function ConfirmDialog({
  title,
  children,
  action,
  busy,
  error,
  onConfirm,
  onClose,
}: {
  title: string
  children: ReactNode
  action: string
  busy: boolean
  error: Error | null
  onConfirm: () => void
  onClose: () => void
}) {
  return (
    <Dialog title={title} onClose={onClose}>
      <div className="mb-4 text-sm text-muted">{children}</div>
      <FormError error={error} />
      <div className="mt-6 flex justify-end gap-2">
        <Button kind="secondary" onClick={onClose}>
          Keep
        </Button>
        <Button kind="danger" loading={busy} onClick={onConfirm}>
          {action}
        </Button>
      </div>
    </Dialog>
  )
}
