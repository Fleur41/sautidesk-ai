import { expect, test } from 'vitest'
import { addDays, addMonths, dayOf, monthGrid, startOfDay } from './days'

test('a day belongs to the business timezone', () => {
  expect(dayOf('2026-12-28T22:30:00Z', 'Africa/Nairobi')).toBe('2026-12-29')
  expect(startOfDay('2026-12-29', 'Africa/Nairobi')).toBe('2026-12-28T21:00:00.000Z')
})

test('days start at midnight around clock changes', () => {
  expect(startOfDay('2026-03-08', 'America/New_York')).toBe('2026-03-08T05:00:00.000Z')
  expect(startOfDay('2026-03-09', 'America/New_York')).toBe('2026-03-09T04:00:00.000Z')
  expect(startOfDay('2026-10-04', 'Australia/Sydney')).toBe('2026-10-03T14:00:00.000Z')
  expect(startOfDay('2026-10-05', 'Australia/Sydney')).toBe('2026-10-04T13:00:00.000Z')
})

test('the calendar shows whole weeks from Monday', () => {
  const grid = monthGrid('2026-12')
  expect([grid[0], grid.at(-1), grid.length]).toEqual(['2026-11-30', '2027-01-03', 35])
  expect(monthGrid('2027-02')).toHaveLength(28)
  expect(addMonths('2026-12', 1)).toBe('2027-01')
  expect(addDays('2026-12-31', 1)).toBe('2027-01-01')
})
