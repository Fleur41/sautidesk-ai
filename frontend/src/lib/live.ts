import { type QueryClient, useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { LIVE_URL, renewToken, session } from './api'
import type { CallDetail, CallMessage } from './types'

type LiveEvent =
  | { type: 'ready' | 'ping'; data: object }
  | { type: 'call.updated' | 'call.deleted'; data: { id: string } }
  | { type: 'call.message'; data: Omit<CallMessage, 'created_at'> & { call_id: string } }
  | { type: 'appointment.updated' | 'notification.created'; data: object }

/** Bring what is on screen up to date with one event from the server. */
export function applyEvent(client: QueryClient, event: LiveEvent) {
  const refresh = (...keys: string[]) =>
    keys.forEach((key) => void client.invalidateQueries({ queryKey: [key] }))
  switch (event.type) {
    case 'ready': // Something may have happened while we were disconnected.
      void client.invalidateQueries()
      break
    case 'call.message': {
      const { call_id, ...message } = event.data
      client.setQueryData<CallDetail>(['call', call_id], (call) => {
        if (!call) return call
        const known = call.messages.some((m) => m.id === message.id)
        return {
          ...call,
          messages: known // Sent again when the caller interrupts it.
            ? call.messages.map((m) => (m.id === message.id ? { ...m, ...message } : m))
            : [...call.messages, { ...message, created_at: new Date().toISOString() }],
        }
      })
      break
    }
    case 'call.updated':
      refresh('dashboard', 'calls', 'customers', 'analytics')
      void client.invalidateQueries({ queryKey: ['call', event.data.id] })
      break
    case 'call.deleted':
      refresh('dashboard', 'calls', 'customers', 'analytics')
      break
    case 'appointment.updated':
      refresh('dashboard', 'appointments', 'analytics')
      break
    case 'notification.created':
      refresh('dashboard', 'notifications')
  }
}

const UNAUTHORIZED = 4401
const SILENCE_MS = 60_000 // The server pings every 25 seconds.

/** Keep one live connection open while signed in. Returns whether it is connected. */
export function useLiveUpdates(): boolean {
  const client = useQueryClient()
  const [connected, setConnected] = useState(false)

  useEffect(() => {
    let socket: WebSocket | undefined
    let retry: ReturnType<typeof setTimeout>
    let silence: ReturnType<typeof setTimeout>
    let failures = 0
    let stopped = false

    const listen = () => {
      clearTimeout(silence)
      silence = setTimeout(() => socket?.close(), SILENCE_MS)
    }
    const connect = () => {
      const token = session.read()?.access_token
      if (stopped || !token) return
      const current = new WebSocket(LIVE_URL)
      socket = current
      listen()
      current.onopen = () => current.send(JSON.stringify({ token }))
      current.onmessage = ({ data }) => {
        listen()
        const event = JSON.parse(data) as LiveEvent
        if (event.type === 'ready') {
          failures = 0
          setConnected(true)
        }
        applyEvent(client, event)
      }
      current.onclose = async ({ code }) => {
        clearTimeout(silence)
        if (stopped) return
        setConnected(false)
        // A refused refresh signs the user out, and that unmounts this hook.
        if (code === UNAUTHORIZED) await renewToken(token).catch(() => undefined)
        if (!stopped) retry = setTimeout(connect, Math.min(1000 * 2 ** failures++, 30_000))
      }
    }
    connect()
    return () => {
      stopped = true
      clearTimeout(retry)
      clearTimeout(silence)
      socket?.close()
    }
  }, [client])

  return connected
}
