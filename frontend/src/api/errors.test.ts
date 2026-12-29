import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'
import { describe, expect, it } from 'vitest'
import { ApiError, NETWORK_ERROR, toApiError, UNKNOWN_ERROR } from './errors'

function axiosErrorWith(status: number, data: unknown, headers = {}): AxiosError {
  const config = { headers: new AxiosHeaders() }
  const response = { status, data, statusText: '', headers, config } as AxiosResponse
  return new AxiosError('Request failed', 'ERR_BAD_RESPONSE', config, null, response)
}

describe('toApiError', () => {
  it('uses the message and code from a Problem Details response', () => {
    const error = toApiError(
      axiosErrorWith(422, {
        status: 422,
        title: 'Unprocessable Content',
        detail: 'Only 2 units available.',
        code: 'STOCK_INSUFFICIENT',
      }),
    )

    expect(error).toBeInstanceOf(ApiError)
    expect(error.status).toBe(422)
    expect(error.code).toBe('STOCK_INSUFFICIENT')
    expect(error.message).toBe('Only 2 units available.')
  })

  it('keeps field errors from validation failures', () => {
    const error = toApiError(
      axiosErrorWith(400, {
        detail: 'Request validation failed.',
        code: 'VALIDATION_FAILED',
        errors: [{ field: 'assetCode', message: 'must not be blank' }],
      }),
    )

    expect(error.fieldErrors).toEqual([{ field: 'assetCode', message: 'must not be blank' }])
  })

  it('gives the number of the request for unexpected errors only', () => {
    const number = { 'x-request-id': 'req-7' }

    expect(toApiError(axiosErrorWith(500, { detail: 'Try again.' }, number)).message).toBe(
      'Try again. Number for your administrator: req-7',
    )
    expect(toApiError(axiosErrorWith(422, { detail: 'Too many.' }, number)).message).toBe(
      'Too many.',
    )
  })

  it('explains network failures in plain words', () => {
    const error = toApiError(new AxiosError('Network Error', 'ERR_NETWORK'))

    expect(error.status).toBe(0)
    expect(error.code).toBe(NETWORK_ERROR)
    expect(error.message).toMatch(/cannot reach the server/i)
  })

  it('handles responses that are not Problem Details', () => {
    const error = toApiError(axiosErrorWith(502, '<html>Bad gateway</html>'))

    expect(error.code).toBe(UNKNOWN_ERROR)
    expect(error.message).toContain('502')
  })

  it('never exposes internal error text of unknown errors', () => {
    const error = toApiError(new TypeError('x is undefined'))

    expect(error.message).not.toContain('undefined')
  })
})
