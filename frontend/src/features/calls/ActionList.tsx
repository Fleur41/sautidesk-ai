import { CircleCheck, CircleX } from 'lucide-react'
import { words } from '../../lib/format'
import type { CallAction } from '../../lib/types'

export function ActionList({ actions }: { actions: CallAction[] }) {
  return (
    <ul className="space-y-2 text-sm">
      {actions.map((action) => {
        const Icon = action.succeeded ? CircleCheck : CircleX
        return (
          <li key={action.id} className="flex items-center gap-2">
            <Icon className={`size-4 shrink-0 ${action.succeeded ? 'text-emerald-600' : 'text-red-600'}`} aria-hidden />
            {words(action.tool)}
            {!action.succeeded && <span className="text-muted">(did not work)</span>}
          </li>
        )
      })}
    </ul>
  )
}
