import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen } from '@testing-library/react'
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
  '/business': { id: 'b', name: 'Uzima Clinic', timezone: 'Africa/Nairobi', twilio_number: null },
  '/notifications/unread-count': { unread: 3 },
  '/calls': { items: [call], total: 1, page: 1, page_size: 20 },
  '/calls/c1': { ...call, messages: [{ id: 1, role: 'caller', text: 'How much is it?', interrupted: false, created_at: call.started_at }], actions: [] },
}

class QuietSocket {
  close() {}
  send() {}
}

beforeEach(() => {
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
