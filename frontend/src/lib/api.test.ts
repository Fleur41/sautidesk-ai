import { beforeEach, expect, test, vi } from 'vitest'
import { api, session } from './api'

const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status })
const expired = () => json(401, { error: { code: 'unauthorized', message: 'Expired' } })

let refresh: () => Response
const fetchMock = vi.fn(async (url: string, init: RequestInit) => {
  if (url.endsWith('/auth/refresh')) return refresh()
  const { Authorization } = init.headers as Record<string, string>
  return Authorization === 'Bearer new' ? json(200, { ok: true }) : expired()
})

beforeEach(() => {
  fetchMock.mockClear()
  vi.stubGlobal('fetch', fetchMock)
  session.write({ access_token: 'old', refresh_token: 'r1' })
  refresh = () => json(200, { access_token: 'new', refresh_token: 'r2', user: { email: 'a@b.c' } })
})

const refreshes = () => fetchMock.mock.calls.filter(([url]) => url.endsWith('/auth/refresh')).length

test('requests that expire together refresh once', async () => {
  await Promise.all([api.get('/a'), api.get('/b'), api.get('/c')])
  expect(refreshes()).toBe(1)
  expect(session.read()).toEqual({ access_token: 'new', refresh_token: 'r2' })
})

test('a refused refresh signs out', async () => {
  refresh = expired
  await expect(api.get('/a')).rejects.toMatchObject({ code: 'signed_out' })
  expect(session.signedIn()).toBe(false)
})

test('a server problem does not sign out', async () => {
  refresh = () => new Response('<html>Bad gateway</html>', { status: 502 })
  await expect(api.get('/a')).rejects.toMatchObject({ status: 502 })
  expect(session.signedIn()).toBe(true)
})

test('empty filters are left out of the address', async () => {
  session.write({ access_token: 'new', refresh_token: 'r' })
  await api.get('/calls', { q: '', page: 2, status: undefined })
  expect(fetchMock.mock.calls[0]?.[0]).toBe('http://api.test/api/v1/calls?page=2')
})
