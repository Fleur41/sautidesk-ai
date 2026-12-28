import { expect, test } from 'vitest'
import { axisTicks } from '../analytics/TrendChart'
import { hoursProblem } from './HoursForm'

test('opening hours are checked before saving', () => {
  const morning = { weekday: 0, opens_at: '08:00', closes_at: '12:00' }
  expect(hoursProblem([{ ...morning, opens_at: '12:00', closes_at: '14:00' }, morning])).toBeNull()
  expect(hoursProblem([morning, { ...morning, opens_at: '11:00', closes_at: '14:00' }])).toBe('Monday: the opening times overlap.')
  expect(hoursProblem([{ weekday: 6, opens_at: '10:00', closes_at: '09:00' }])).toContain('Sunday')
})

test('chart axes use round numbers and always cover the data', () => {
  expect(axisTicks(0)).toEqual([0, 1])
  expect(axisTicks(3)).toEqual([0, 1, 2, 3])
  expect(axisTicks(21)).toEqual([0, 10, 20, 30])
  expect(axisTicks(430).at(-1)).toBeGreaterThanOrEqual(430)
})
