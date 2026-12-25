/** Round steps from zero to at least `max`: at most five, each 1, 2 or 5 times a power of ten. */
export function axisSteps(max: number): number[] {
  if (max <= 0) {
    return [0, 1]
  }
  const power = 10 ** Math.floor(Math.log10(max / 5))
  const step = [1, 2, 5, 10].map((factor) => factor * power).find((size) => size * 5 >= max)!
  const count = Math.ceil(max / step)
  // Rounded, because 3 * 0.1 is not 0.3.
  return Array.from({ length: count + 1 }, (_, index) => Number((index * step).toPrecision(12)))
}
