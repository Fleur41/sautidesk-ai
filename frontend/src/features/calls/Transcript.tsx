import { AudioLines, Headset, MessagesSquare, User } from 'lucide-react'
import { useEffect, useRef } from 'react'
import { EmptyState } from '../../components/ui'
import { clockTime } from '../../lib/format'
import { useBusiness } from '../../lib/queries'
import type { CallMessage } from '../../lib/types'

const SPEAKERS = {
  caller: { name: 'Caller', icon: User, bubble: 'bg-canvas' },
  agent: { name: 'SautiDesk AI', icon: AudioLines, bubble: 'bg-teal-50' },
  staff: { name: 'Your team', icon: Headset, bubble: 'bg-voice/35' },
}

export function Transcript({ messages, live = false }: { messages: CallMessage[]; live?: boolean }) {
  const { data: business } = useBusiness()
  const box = useRef<HTMLDivElement>(null)
  const following = useRef(true) // Stop scrolling along once the reader scrolls up.
  const last = messages.at(-1)

  useEffect(() => {
    if (live && following.current) box.current?.scrollTo({ top: box.current.scrollHeight })
  }, [live, last?.id])

  if (!messages.length) {
    return (
      <EmptyState icon={MessagesSquare} title="Nothing was said">
        {live ? 'The conversation appears here as it happens.' : 'This call has no transcript.'}
      </EmptyState>
    )
  }
  return (
    <div
      ref={box}
      tabIndex={0}
      role="log"
      aria-label="Transcript"
      aria-live={live ? 'polite' : 'off'}
      className={live ? 'max-h-[28rem] overflow-y-auto pr-1' : ''}
      onScroll={({ currentTarget: el }) => {
        following.current = el.scrollHeight - el.scrollTop - el.clientHeight < 60
      }}
    >
      <ol className="space-y-4">
        {messages.map((message) => {
          const { name, icon: Icon, bubble } = SPEAKERS[message.role]
          return (
            <li key={message.id} className={`flex items-end gap-2 ${message.role === 'caller' ? '' : 'flex-row-reverse'}`}>
              <span className={`rounded-full p-2.5 ${bubble}`}>
                <Icon className="size-4" aria-hidden />
              </span>
              <div className={`max-w-[80%] rounded-2xl px-4 py-3 ${message.role === 'caller' ? 'rounded-bl-md' : 'rounded-br-md'} ${bubble}`}>
                <p className="mb-0.5 text-xs font-semibold text-muted">{name}</p>
                <p className="break-words whitespace-pre-wrap">{message.text}</p>
                <p className="mt-1 text-xs text-muted">
                  {clockTime(message.created_at, business?.timezone)}
                  {message.interrupted && ' · interrupted by the caller'}
                </p>
              </div>
            </li>
          )
        })}
      </ol>
    </div>
  )
}
