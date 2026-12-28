/** Calendar days as "2026-12-28", always in the business's timezone and not the reader's. */

const DAY_MS = 86_400_000

export function dayOf(time: string | number, timeZone: string): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone }).format(new Date(time))
}

export function addDays(day: string, count: number): string {
  return new Date(Date.parse(day) + count * DAY_MS).toISOString().slice(0, 10)
}

function offsetAt(time: number, timeZone: string): number {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone,
    hourCycle: 'h23',
    year: 'numeric',
    month: 'numeric',
    day: 'numeric',
    hour: 'numeric',
    minute: 'numeric',
    second: 'numeric',
  }).formatToParts(time)
  const part = (type: string) => Number(parts.find((p) => p.type === type)?.value)
  return (
    Date.UTC(part('year'), part('month') - 1, part('day'), part('hour'), part('minute'), part('second')) -
    Math.floor(time / 1000) * 1000
  )
}

/** The moment a day begins, for asking the API about that day. */
export function startOfDay(day: string, timeZone: string): string {
  const midnight = Date.parse(day)
  const guess = midnight - offsetAt(midnight, timeZone)
  return new Date(midnight - offsetAt(guess, timeZone)).toISOString() // Right near a clock change too.
}

export function addMonths(month: string, count: number): string {
  const [year = 0, number = 1] = month.split('-').map(Number)
  return new Date(Date.UTC(year, number - 1 + count, 1)).toISOString().slice(0, 7)
}

/** Every day of a month, with the days around it that complete the weeks. Weeks start on Monday. */
export function monthGrid(month: string): string[] {
  const first = `${month}-01`
  const start = addDays(first, -((new Date(first).getUTCDay() + 6) % 7))
  const days: string[] = []
  for (let day = start; day < `${addMonths(month, 1)}-01` || days.length % 7; day = addDays(day, 1)) days.push(day)
  return days
}

export function dayName(day: string, options: Intl.DateTimeFormatOptions = { dateStyle: 'full' }): string {
  return new Intl.DateTimeFormat('en-GB', { ...options, timeZone: 'UTC' }).format(new Date(day))
}
