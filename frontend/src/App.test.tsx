import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from './App'
import { session } from './lib/api'

const call = {
  id: 'c1', from_number: '+14155550123', status: 'completed', language: 'en',
  started_at: '2026-12-28T10:00:00Z', ended_at: '2026-12-28T10:01:00Z', duration_seconds: 60,
  summary: 'Asked about prices.', outcome: 'question_answered', escalation_reason: null, customer: null,
}
const ANSWERS: Record<string, unknown> = {
  '/auth/me': { id: 'u', email: 'a@b.c', full_name: 'Sam Owner', role: 'owner' },
  '/business': { id: 'b', name: 'Uzima Clinic', timezone: 'Africa/Nairobi', currency: 'KES', twilio_number: null },
  '/notifications/unread-count': { unread: 3 },
  '/calls': { items: [call], total: 1, page: 1, page_size: 20 },
  '/calls/c1': { ...call, messages: [{ id: 1, role: 'caller', text: 'How much is it?', interrupted: false, created_at: call.started_at }], actions: [] },
}

const service = { id: 's1', name: 'Consultation', duration_minutes: 30, price: '2000.00', active: true }
const customer = { id: 'k1', name: 'Grace', phone: '+254712345678', email: null, language: 'en', notes: '', created_at: call.started_at, total_calls: 0, last_call_at: null }
const booked = {
  id: 'a1', customer, service, call_id: null, source: 'staff', status: 'confirmed', notes: '',
  starts_at: '2099-01-05T07:00:00Z', ends_at: '2099-01-05T07:30:00Z', updated_at: '2026-12-28T10:00:00Z',
}
const EMPTY = { items: [], total: 0, page: 1, page_size: 20 }
Object.assign(ANSWERS, {
  '/services': [service],
  '/appointments': EMPTY,
  '/customers': EMPTY,
  '/appointments/a1': booked,
  '/appointments/availability': { slots: ['2099-01-05T10:00:00+03:00', '2099-01-05T10:30:00+03:00'] },
})

const agent = {
  enabled: true, agent_name: 'Sauti', greeting: '', greeting_sw: '', default_language: 'sw',
  kiswahili_enabled: true, voice: 'default', knowledge: 'Free parking.', escalation_phone: '+254700000000',
}
const totals = { calls: 4, answered: 3, missed: 1, bookings: 2 }
Object.assign(ANSWERS, {
  '/agent': agent,
  '/business/hours': [{ weekday: 0, opens_at: '08:00:00', closes_at: '18:00:00' }],
  '/business/faqs': [],
  '/analytics': {
    days: [{ day: '2026-12-27', ...totals, calls: 1 }, { day: '2026-12-28', ...totals, calls: 3 }],
    totals, previous_totals: { calls: 2, answered: 2, missed: 0, bookings: 2 },
    top_services: [{ service_id: 's1', name: 'Consultation', bookings: 2 }],
    bookings_by_status: { confirmed: 2 }, average_duration_seconds: 75, calls_by_language: { en: 4 }, calls_by_outcome: { booked: 2 },
  },
})

// jsdom may lack the dialog methods.
HTMLDialogElement.prototype.showModal ??= function () { this.open = true }
HTMLDialogElement.prototype.close ??= function () { this.open = false }
Element.prototype.scrollTo ??= () => {} // jsdom has no scrolling either.

class QuietSocket {
  close() {}
  send() {}
}

let sent: [string, string, Record<string, unknown>][] = []
let refusals: { code: string; message: string }[] = []

beforeEach(() => {
  sent = []
  refusals = []
  localStorage.clear()
  vi.stubGlobal('WebSocket', QuietSocket)
  vi.stubGlobal('scrollTo', vi.fn())
  vi.stubGlobal('fetch', vi.fn(async (url: string, init: RequestInit) => {
    const path = new URL(url).pathname.replace('/api/v1', '')
    if (path === '/auth/login') {
      const right = String(init.body).includes('correct horse')
      return new Response(
        JSON.stringify(right ? { access_token: 'a', refresh_token: 'r' } : { error: { code: 'unauthorized', message: 'Incorrect email or password.' } }),
        { status: right ? 200 : 401 },
      )
    }
    if (init.method === 'POST' || init.method === 'PATCH') {
      const body = JSON.parse(String(init.body))
      sent.push([init.method, path, body])
      if (refusals.length) return new Response(JSON.stringify({ error: refusals.shift() }), { status: 409 })
      return new Response(JSON.stringify(path === '/customers' ? { ...customer, ...body } : path === '/agent' ? { ...agent, ...body } : { ...booked, ...body }), { status: 200 })
    }
    return new Response(JSON.stringify(ANSWERS[path] ?? { error: { code: 'not_found', message: 'Not found' } }), { status: ANSWERS[path] ? 200 : 404 })
  }))
})
afterEach(cleanup)

const open = (path: string) =>
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <MemoryRouter initialEntries={[path]}>
        <App />
      </MemoryRouter>
    </QueryClientProvider>,
  )

test('signing in opens the page that was asked for', async () => {
  const user = userEvent.setup()
  open('/calls')
  await user.type(screen.getByLabelText('Email'), 'a@b.c')
  await user.type(screen.getByLabelText('Password'), 'wrong')
  await user.click(screen.getByRole('button', { name: 'Sign in' }))
  expect((await screen.findByRole('alert')).textContent).toBe('Incorrect email or password.')
  await user.clear(screen.getByLabelText('Password'))
  await user.type(screen.getByLabelText('Password'), 'correct horse')
  await user.click(screen.getByRole('button', { name: 'Sign in' }))
  expect(await screen.findByText('Asked about prices.')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Notifications, 3 unread' })).toBeTruthy()
})

test('the eye shows and hides the password without signing in', async () => {
  const user = userEvent.setup()
  open('/')
  const password = screen.getByLabelText<HTMLInputElement>('Password')
  await user.type(password, 'correct horse')
  expect(password.type).toBe('password')
  await user.click(screen.getByRole('button', { name: 'Show password' }))
  expect([password.type, password.value]).toEqual(['text', 'correct horse'])
  await user.click(screen.getByRole('button', { name: 'Hide password' }))
  expect(password.type).toBe('password')
  expect(screen.queryByRole('alert')).toBeNull()
})

test('a call shows its transcript, and an unknown one says so', async () => {
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/calls/c1')
  expect(await screen.findByText('How much is it?')).toBeTruthy()
  cleanup()
  open('/calls/nope')
  expect(await screen.findByText('Not found')).toBeTruthy()
})

test('a new page starts at the top, and a filter leaves the page where it is', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/customers')
  await screen.findByText('No customers yet')
  expect(window.scrollTo).not.toHaveBeenCalled()
  const menu = within(screen.getByRole('navigation', { name: 'Main' }))
  await user.click(menu.getByRole('link', { name: 'Call History' }))
  await screen.findByText('Asked about prices.')
  expect(vi.mocked(window.scrollTo).mock.calls).toEqual([[0, 0]])
  await user.selectOptions(screen.getAllByRole('combobox')[0]!, 'completed')
  await screen.findByText('Asked about prices.')
  expect(window.scrollTo).toHaveBeenCalledTimes(1)
})

test('booking for a new customer adds them first', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/appointments?open=new')
  expect(await screen.findByText('Choose a customer, or add a new one.')).toBeTruthy()
  await user.click(await screen.findByRole('button', { name: 'Add a new customer' }))
  expect(screen.getByText('Choose a service to see the free times.')).toBeTruthy()
  await user.type(screen.getByLabelText('Customer name'), 'Grace')
  await user.type(screen.getByLabelText(/Phone number/), '0712345678')
  await user.selectOptions(screen.getByLabelText('Service'), 's1')
  const book = screen.getByRole('button', { name: 'Book appointment' })
  expect(book).toHaveProperty('disabled', true)
  expect(await screen.findByText('Choose a time.')).toBeTruthy()
  await user.click(await screen.findByRole('radio', { name: '10:30' }))
  expect(screen.queryByText('Choose a time.')).toBeNull()
  await user.click(book)
  await waitFor(() => expect(sent).toHaveLength(2))
  expect(sent.filter(([, path]) => path === '/customers')).toHaveLength(1)
  expect(sent.find(([, path]) => path === '/appointments')?.[2]).toMatchObject({
    customer_id: 'k1', service_id: 's1', starts_at: '2099-01-05T10:30:00+03:00', status: 'confirmed',
  })
})

test('a refused booking says why and keeps the form', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  ANSWERS['/customers/k1'] = customer
  refusals = [{ code: 'slot_unavailable', message: 'That time is already booked.' }]
  open('/appointments?open=new&customer=k1')
  await user.selectOptions(await screen.findByLabelText('Service'), 's1')
  await user.click(await screen.findByRole('radio', { name: '10:00' }))
  await user.click(screen.getByRole('button', { name: 'Book appointment' }))
  expect((await screen.findByRole('alert')).textContent).toBe('That time is already booked.')
  expect(sent.map(([, path]) => path)).toEqual(['/appointments'])
})

test('moving an appointment sends the version that was on screen', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/appointments?open=a1')
  await user.click(await screen.findByRole('button', { name: 'Change' }))
  await user.click(await screen.findByRole('radio', { name: '10:30' }))
  await user.click(screen.getByRole('button', { name: 'Save changes' }))
  await screen.findByText('Your team')
  expect(sent).toEqual([
    ['PATCH', '/appointments/a1', { service_id: 's1', starts_at: '2099-01-05T10:30:00+03:00', notes: '', expected_updated_at: booked.updated_at }],
  ])
})

test('settings send only what changed, and other tabs keep what was typed', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/settings')
  await user.clear(await screen.findByLabelText(/Your team's phone number/))
  await user.click(screen.getByRole('button', { name: 'Language & voice' }))
  await user.click(screen.getByRole('checkbox', { name: /Offer Kiswahili/ }))
  await user.click(screen.getByRole('button', { name: 'Save changes' }))
  await waitFor(() => expect(sent).toHaveLength(1))
  await user.click(screen.getByRole('button', { name: 'General' }))
  await user.click(screen.getByRole('button', { name: 'Save changes' }))
  await waitFor(() => expect(sent).toHaveLength(2))
  expect(sent).toEqual([
    ['PATCH', '/agent', { kiswahili_enabled: false, default_language: 'en' }],
    ['PATCH', '/agent', { escalation_phone: null }],
  ])
})

test('the settings menu opens one setting and keeps what was typed', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/settings')
  await user.click(await screen.findByRole('link', { name: /Language & voice.*English \+ Kiswahili/ }))
  await user.click(screen.getByRole('checkbox', { name: /Offer Kiswahili/ }))
  await user.click(screen.getByRole('link', { name: 'All settings' }))
  await user.click(screen.getByRole('link', { name: /Language & voice/ }))
  expect(screen.getByRole('checkbox', { name: /Offer Kiswahili/ })).toHaveProperty('checked', false)
})

test('appointments are listed under their day', async () => {
  session.write({ access_token: 'a', refresh_token: 'r' })
  const later = { ...booked, id: 'a2', starts_at: '2099-01-05T21:30:00Z', ends_at: '2099-01-05T22:00:00Z' } // Already the 6th in Nairobi.
  ANSWERS['/appointments'] = { ...EMPTY, items: [booked, later], total: 2 }
  open('/appointments')
  const first = await screen.findByRole('region', { name: /Monday,? 5 January 2099/ })
  expect(within(first).getAllByRole('link')).toHaveLength(1)
  expect(within(screen.getByRole('region', { name: /Tuesday,? 6 January 2099/ })).getByText('00:30 – 01:00')).toBeTruthy()
  ANSWERS['/appointments'] = EMPTY
})

test('staff can read the settings but not change them', async () => {
  const owner = ANSWERS['/auth/me']
  ANSWERS['/auth/me'] = { ...(owner as object), role: 'staff' }
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/settings?tab=services')
  expect(await screen.findByText(/Only the owner can change/)).toBeTruthy()
  expect(await screen.findByText('Consultation')).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Add service' })).toBeNull()
  ANSWERS['/auth/me'] = owner
})

test('the search box finds customers and calls', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/notifications')
  await user.type(await screen.findByLabelText('Search customers and calls'), 'prices & more{Enter}')
  expect(await screen.findByText('Results for “prices & more”')).toBeTruthy()
  expect(await screen.findByText('Asked about prices.')).toBeTruthy()
  expect(await screen.findByText('No customers match')).toBeTruthy()
  const asked = vi.mocked(fetch).mock.calls.map(([url]) => new URL(String(url)))
  expect(asked.filter((url) => url.searchParams.get('q') === 'prices & more').map((url) => url.pathname).toSorted()).toEqual(['/api/v1/calls', '/api/v1/customers'])
})

test('a live call shows its details and what the agent did', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  const live = { ...call, id: 'c2', status: 'in_progress', ended_at: null, customer }
  const metric = { today: 1, yesterday: 0 }
  ANSWERS['/dashboard'] = {
    agent_online: true, agent_name: 'Sauti', total_calls: metric, answered_calls: metric, missed_calls: metric,
    bookings_made: metric, upcoming_this_week: 0, unread_notifications: 0, live_calls: [live], recent_calls: [],
  }
  ANSWERS['/calls/c2'] = { ...live, messages: [{ id: 1, role: 'caller', text: 'I need an appointment.', interrupted: false, created_at: call.started_at }], actions: [{ id: 1, tool: 'book_appointment', succeeded: true, created_at: call.started_at }] }
  open('/')
  await user.click(await screen.findByRole('link', { name: /“I need an appointment.”/ }))
  await user.click(await screen.findByRole('button', { name: 'Actions' }))
  expect(await screen.findByText('Book appointment')).toBeTruthy()
  await user.click(screen.getByRole('button', { name: 'Call info' }))
  expect(screen.getByRole('link', { name: 'Open customer' }).getAttribute('href')).toBe('/customers/k1')
  expect(within(screen.getByRole('navigation', { name: 'Shortcuts' })).getByRole('link', { current: 'page' }).textContent).toContain('Calls')
})

test('a figure on the dashboard opens the calls it counts', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  const metric = { today: 1, yesterday: 0 }
  ANSWERS['/dashboard'] = {
    agent_online: true, agent_name: 'Sauti', total_calls: metric, answered_calls: metric, missed_calls: metric,
    bookings_made: metric, upcoming_this_week: 0, unread_notifications: 0, live_calls: [], recent_calls: [],
  }
  open('/')
  await user.click(await screen.findByRole('link', { name: 'Missed' }))
  expect((await screen.findByLabelText<HTMLSelectElement>('Status')).selectedOptions[0]?.text).toBe('Missed or dropped')
  expect(await screen.findByText('Asked about prices.')).toBeTruthy()
  const asked = vi.mocked(fetch).mock.calls.map(([url]) => new URL(String(url))).findLast((url) => url.pathname.endsWith('/calls'))
  expect(asked?.searchParams.getAll('status')).toEqual(['missed', 'failed'])
})

test('analytics compares with the period before and reads by keyboard', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/analytics')
  expect(await screen.findByText('100% more than before')).toBeTruthy()
  expect(screen.getByText('75%')).toBeTruthy()
  act(() => screen.getByRole('group', { name: /Calls per day/ }).focus())
  expect(await screen.findByText('Mon 28 Dec')).toBeTruthy()
  await user.keyboard('{ArrowLeft}')
  expect(await screen.findByText('Sun 27 Dec')).toBeTruthy()
})

test('a forgotten password can be replaced with the link from the email', async () => {
  const user = userEvent.setup()
  open('/')
  await user.click(screen.getByRole('button', { name: 'Forgot your password?' }))
  expect(screen.queryByLabelText('Password')).toBeNull()
  await user.type(screen.getByLabelText('Email'), 'a@b.c')
  await user.click(screen.getByRole('button', { name: 'Send the link' }))
  expect((await screen.findByRole('status')).textContent).toContain('If that email has an account')
  cleanup()

  session.write({ access_token: 'a', refresh_token: 'r' })
  refusals = [{ code: 'invalid_link', message: 'This link has expired.' }]
  open('/reset-password#the-token')
  await user.type(screen.getByLabelText(/New password/), 'a new password')
  await user.click(screen.getByRole('button', { name: 'Change password' }))
  expect((await screen.findByRole('alert')).textContent).toBe('This link has expired.')
  expect(session.signedIn()).toBe(true)
  await user.click(screen.getByRole('button', { name: 'Change password' }))
  await user.click(await screen.findByRole('link', { name: 'Go to sign in' }))
  expect(screen.getByRole('heading', { name: 'Welcome back' })).toBeTruthy()
  expect(sent.at(-1)).toEqual(['POST', '/auth/password/reset', { token: 'the-token', password: 'a new password' }])
})
