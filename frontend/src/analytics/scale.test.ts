import { describe, expect, it } from 'vitest'
import { axisTicks } from './scale'

describe('axisTicks', () => {
  it.each([
    [7.25, [0, 2, 4, 6, 8]],
    [100, [0, 20, 40, 60, 80, 100]],
    [0.3, [0, 0.1, 0.2, 0.3]],
    [1234, [0, 500, 1000, 1500]],
    [0, [0, 1]],
  ])('covers 0 to %d in round steps', (max, ticks) => {
    expect(axisTicks(max)).toEqual(ticks)
  })
})
