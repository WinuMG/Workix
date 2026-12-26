/**
 * Round axis steps for values from zero to `max`: at most five steps of 1, 2 or 5 times a power of ten, the last at
 * or above `max`.
 */
export function axisTicks(max: number): number[] {
  if (max <= 0) {
    return [0, 1]
  }
  const rough = max / 5
  const power = 10 ** Math.floor(Math.log10(rough))
  const step = power * [1, 2, 5, 10].find((factor) => factor * power >= rough * (1 - 1e-9))!
  const count = Math.ceil(max / step - 1e-9)
  // Rounded, because 3 * 0.1 is not 0.3.
  return Array.from({ length: count + 1 }, (_, index) => Number((index * step).toPrecision(12)))
}
