const BARS = [30, 55, 80, 45, 95, 60, 35, 75, 100, 50, 85, 40, 65, 90, 55, 30, 70, 45, 85, 60, 35, 50]

/** A decoration that says the agent is at work. It does not follow the real sound: the backend gets none. */
export function Wave() {
  return (
    <div className="wave my-auto flex h-20 items-center justify-center gap-1.5" aria-hidden>
      {BARS.map((height, index) => (
        <span
          key={index}
          className={`w-1.5 rounded-full ${index % 4 === 0 ? 'bg-lime-500' : 'bg-teal'}`}
          style={{ height: `${height}%`, animationDelay: `${index * -130}ms` }}
        />
      ))}
    </div>
  )
}
