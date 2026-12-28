import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, waitFor } from '@testing-library/react'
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

// jsdom may lack the dialog methods.
HTMLDialogElement.prototype.showModal ??= function () { this.open = true }
HTMLDialogElement.prototype.close ??= function () { this.open = false }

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
      return new Response(JSON.stringify(path === '/customers' ? { ...customer, ...body } : { ...booked, ...body }), { status: 200 })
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

test('a call shows its transcript, and an unknown one says so', async () => {
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/calls/c1')
  expect(await screen.findByText('How much is it?')).toBeTruthy()
  cleanup()
  open('/calls/nope')
  expect(await screen.findByText('Not found')).toBeTruthy()
})

test('booking for a new customer adds them first', async () => {
  const user = userEvent.setup()
  session.write({ access_token: 'a', refresh_token: 'r' })
  open('/appointments?open=new')
  await user.click(await screen.findByRole('button', { name: 'Add a new customer' }))
  await user.type(screen.getByLabelText('Customer name'), 'Grace')
  await user.type(screen.getByLabelText(/Phone number/), '0712345678')
  await user.selectOptions(screen.getByLabelText('Service'), 's1')
  const book = screen.getByRole('button', { name: 'Book appointment' })
  expect(book).toHaveProperty('disabled', true)
  await user.click(await screen.findByRole('radio', { name: '10:30' }))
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
