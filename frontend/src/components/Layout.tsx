import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Bell, Bot, CalendarDays, ChartLine, History, House, LayoutDashboard, LogOut, Menu, PhoneCall, Search, Users, X } from 'lucide-react'
import { type SubmitEvent, Suspense, useEffect, useState } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigate, useSearchParams } from 'react-router'
import { api } from '../lib/api'
import { useLiveUpdates } from '../lib/live'
import { useBusiness, useUser } from '../lib/queries'
import { inputStyle, Loading } from './ui'

const NAV = [
  { to: '/', label: 'Dashboard', icon: LayoutDashboard },
  { to: '/live', label: 'Live Calls', icon: PhoneCall },
  { to: '/calls', label: 'Call History', icon: History },
  { to: '/appointments', label: 'Appointments', icon: CalendarDays },
  { to: '/customers', label: 'Customers', icon: Users },
  { to: '/analytics', label: 'Analytics', icon: ChartLine },
  { to: '/settings', label: 'Agent Settings', icon: Bot },
  { to: '/notifications', label: 'Notifications', icon: Bell },
]

/** The bar at the bottom of small screens. `also` lists other pages that belong to the same place. */
const SHORTCUTS = [
  { to: '/', label: 'Home', icon: House },
  { to: '/live', label: 'Calls', icon: PhoneCall, also: '/calls' },
  { to: '/appointments', label: 'Bookings', icon: CalendarDays },
  { to: '/settings', label: 'Settings', icon: Bot },
]

function BottomBar() {
  const { pathname } = useLocation()
  return (
    <nav
      aria-label="Shortcuts"
      className="fixed inset-x-3 bottom-[calc(0.75rem+env(safe-area-inset-bottom))] z-20 mx-auto grid max-w-md grid-cols-4 rounded-2xl bg-navy p-1.5 shadow-lg lg:hidden"
    >
      {SHORTCUTS.map(({ to, label, icon: Icon, also }) => {
        const active = pathname === to || (also !== undefined && pathname.startsWith(also))
        return (
          <Link
            key={to}
            to={to}
            aria-current={active ? 'page' : undefined}
            className={`flex min-h-12 flex-col items-center justify-center gap-1 rounded-xl text-xs font-semibold ${active ? 'bg-navy-soft text-teal-300' : 'text-slate-300'}`}
          >
            <Icon className="size-5" aria-hidden /> {label}
          </Link>
        )
      })}
    </nav>
  )
}

function Logo() {
  return (
    <span className="flex items-center gap-2.5 text-lg font-bold text-white">
      <img src="/logo.svg" alt="" className="size-8" />
      <span>
        SautiDesk <span className="text-teal-300">AI</span>
      </span>
    </span>
  )
}

const initialsOf = (name = '') => name.split(/\s+/).map((part) => part[0]).slice(0, 2).join('')

/** Looks through customers and calls. */
function SearchForm() {
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const [params] = useSearchParams()
  const searched = pathname === '/search' ? (params.get('q') ?? '') : ''
  const [text, setText] = useState(searched)
  useEffect(() => setText(searched), [searched])
  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (text.trim()) void navigate(`/search?${new URLSearchParams({ q: text.trim() })}`)
  }
  return (
    <form role="search" aria-label="Everything" onSubmit={submit} className="relative min-w-0 max-w-xl flex-1">
      <Search className="absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted" aria-hidden />
      <input
        type="search"
        aria-label="Search customers and calls"
        placeholder="Search customers and calls"
        className={`${inputStyle} pl-9`}
        maxLength={100}
        value={text}
        onChange={(event) => setText(event.target.value)}
      />
    </form>
  )
}

function UserPanel() {
  const { data: user } = useUser()
  const { data: business } = useBusiness()
  const client = useQueryClient()
  const signOut = async () => {
    await api.logout()
    client.clear() // The next account must not see this one's data.
  }
  return (
    <div className="border-t border-white/10 p-4">
      <div className="flex items-center gap-3">
        <span className="grid size-9 shrink-0 place-items-center rounded-full bg-white text-xs font-bold text-navy uppercase">
          {initialsOf(user?.full_name)}
        </span>
        <div className="min-w-0 text-sm">
          <p className="truncate font-semibold text-white">{user?.full_name}</p>
          <p className="truncate text-xs text-slate-300 capitalize">{user?.role}</p>
          <p className="truncate text-xs text-slate-300">{business?.name}</p>
        </div>
      </div>
      <button
        type="button"
        onClick={signOut}
        className="mt-3 flex min-h-10 w-full items-center gap-2 rounded-lg px-3 text-sm text-slate-200 hover:bg-navy-soft"
      >
        <LogOut className="size-4" aria-hidden /> Sign out on all devices
      </button>
    </div>
  )
}

export function Layout() {
  const connected = useLiveUpdates()
  const [open, setOpen] = useState(false)
  const { pathname } = useLocation()
  const { data: user } = useUser()
  const { data: unread } = useQuery({
    queryKey: ['notifications', 'unread'],
    queryFn: () => api.get<{ unread: number }>('/notifications/unread-count'),
  })
  const count = unread?.unread ?? 0

  useEffect(() => setOpen(false), [pathname])

  return (
    <div className="min-h-dvh lg:pl-60">
      <a href="#main" className="sr-only z-50 rounded bg-white p-3 focus:not-sr-only focus:fixed focus:top-2 focus:left-2">
        Skip to content
      </a>
      {open && <div className="fixed inset-0 z-30 bg-navy/50 lg:hidden" onClick={() => setOpen(false)} aria-hidden />}
      <aside
        id="menu"
        className={`fixed inset-y-0 left-0 z-40 flex w-60 flex-col bg-navy transition-transform lg:visible lg:translate-x-0 ${open ? '' : 'invisible -translate-x-full'}`}
      >
        <div className="flex items-center justify-between p-5">
          <Logo />
          <button type="button" className="p-1 text-white lg:hidden" onClick={() => setOpen(false)} aria-label="Close menu">
            <X className="size-5" />
          </button>
        </div>
        <nav aria-label="Main" className="flex-1 space-y-1 overflow-y-auto px-3">
          {NAV.map(({ to, label, icon: Icon }) => (
            <NavLink
              key={to}
              to={to}
              end={to === '/'}
              className={({ isActive }) =>
                `flex min-h-10 items-center gap-3 rounded-lg px-3 text-sm font-medium ${isActive ? 'bg-teal-dark text-white' : 'text-slate-200 hover:bg-navy-soft'}`
              }
            >
              <Icon className="size-4.5" aria-hidden /> {label}
            </NavLink>
          ))}
        </nav>
        <UserPanel />
      </aside>

      <header className="sticky top-0 z-20 flex h-16 items-center gap-3 border-b border-line bg-white/95 px-4 backdrop-blur sm:px-8">
        <button
          type="button"
          className="-ml-1 p-2 lg:hidden"
          onClick={() => setOpen(true)}
          aria-label="Open menu"
          aria-expanded={open}
          aria-controls="menu"
        >
          <Menu className="size-5" />
        </button>
        <SearchForm />
        <span role="status" className="ml-auto flex items-center gap-2 text-xs text-muted">
          <span className={`size-2 rounded-full ${connected ? 'bg-emerald-500' : 'bg-amber-500'}`} aria-hidden />
          <span className="max-sm:sr-only">{connected ? 'Live' : 'Reconnecting…'}</span>
        </span>
        <Link
          to="/notifications"
          className="relative rounded-lg p-2 hover:bg-canvas"
          aria-label={count ? `Notifications, ${count} unread` : 'Notifications'}
        >
          <Bell className="size-5" aria-hidden />
          {count > 0 && (
            <span className="absolute -top-0.5 -right-0.5 grid h-5 min-w-5 place-items-center rounded-full bg-red-600 px-1 text-[11px] font-bold text-white" aria-hidden>
              {count > 99 ? '99+' : count}
            </span>
          )}
        </Link>
        <span className="grid size-9 shrink-0 place-items-center rounded-full bg-brand text-xs font-bold text-white uppercase max-sm:hidden" aria-hidden>
          {initialsOf(user?.full_name)}
        </span>
      </header>
      <main id="main" className="mx-auto max-w-7xl px-4 pt-6 pb-28 sm:px-8 sm:pt-8 lg:pb-8">
        <Suspense fallback={<Loading />}>
          <Outlet />
        </Suspense>
      </main>
      <BottomBar />
    </div>
  )
}
