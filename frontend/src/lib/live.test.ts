import { QueryClient } from '@tanstack/react-query'
import { expect, test } from 'vitest'
import { duration, timeAgo, words } from './format'
import { applyEvent } from './live'
import type { CallDetail } from './types'

const line = { id: 7, role: 'agent' as const, text: 'Hello', interrupted: false }

test('a line is added once and updated when interrupted', () => {
  const client = new QueryClient()
  client.setQueryData(['call', 'c1'], { id: 'c1', messages: [] } as unknown as CallDetail)
  applyEvent(client, { type: 'call.message', data: { call_id: 'c1', ...line } })
  applyEvent(client, { type: 'call.message', data: { call_id: 'c1', ...line, interrupted: true } })
  const messages = client.getQueryData<CallDetail>(['call', 'c1'])?.messages
  expect(messages).toHaveLength(1)
  expect(messages?.[0]).toMatchObject({ text: 'Hello', interrupted: true })
})

test('a line for a call nobody is looking at is ignored', () => {
  const client = new QueryClient()
  applyEvent(client, { type: 'call.message', data: { call_id: 'c2', ...line } })
  expect(client.getQueryData(['call', 'c2'])).toBeUndefined()
})

test('formatting', () => {
  expect(duration(137)).toBe('02:17')
  expect(duration(3725)).toBe('01:02:05')
  expect(words('question_answered')).toBe('Question answered')
  expect(timeAgo('2026-12-28T10:00:00Z', Date.parse('2026-12-28T12:30:00Z'))).toBe('2 h ago')
})
