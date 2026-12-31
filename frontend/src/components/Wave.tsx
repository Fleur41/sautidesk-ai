const BARS = [30, 55, 80, 45, 95, 60, 35, 75, 100, 50, 85, 40, 65, 90, 55, 30, 70, 45, 85, 60, 35, 50]

/** A decoration that says the agent is at work. It does not follow the real sound: the backend gets none. */
export function Wave({ bars = BARS.length, className = 'h-20 justify-center gap-1.5' }: { bars?: number; className?: string }) {
  return (
    <div className={`wave flex items-center overflow-hidden ${className}`} aria-hidden>
      {Array.from({ length: bars }, (_, index) => (
        <span
          key={index}
          className={`w-1 shrink-0 rounded-full ${index % 4 === 0 ? 'bg-voice' : 'bg-teal'}`}
          style={{ height: `${BARS[(index * 5) % BARS.length]}%`, animationDelay: `${index * -130}ms` }}
        />
      ))}
    </div>
  )
}
