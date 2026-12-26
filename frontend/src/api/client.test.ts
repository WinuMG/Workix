import { AxiosError, type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient, setAuthHandlers } from './client'
import { ApiError } from './errors'

/** Fake server: answers each request from the handler and records it. */
function fakeServer(
  handler: (config: InternalAxiosRequestConfig) => { status: number; data?: unknown },
) {
  const requests: InternalAxiosRequestConfig[] = []
  const adapter: AxiosAdapter = async (config) => {
    requests.push(config)
    const { status, data = {} } = handler(config)
    const response = { status, data, statusText: '', headers: {}, config }
    if (status >= 400) {
      throw new AxiosError('Request failed', 'ERR_BAD_RESPONSE', config, null, response)
    }
    return response
  }
  apiClient.defaults.adapter = adapter
  return requests
}

const authHeader = (config: InternalAxiosRequestConfig) => config.headers.get('Authorization')

describe('apiClient', () => {
  let token: string | null
  const refresh = vi.fn<() => Promise<boolean>>()

  beforeEach(() => {
    token = 'old-token'
    refresh.mockReset()
    setAuthHandlers({ getAccessToken: () => token, refresh })
  })

  afterEach(() => {
    apiClient.defaults.adapter = undefined
  })

  it('sends the access token', async () => {
    const requests = fakeServer(() => ({ status: 200 }))

    await apiClient.get('/equipment')

    expect(authHeader(requests[0])).toBe('Bearer old-token')
  })

  it('does not send the access token to the auth endpoints', async () => {
    const requests = fakeServer(() => ({ status: 200 }))

    await apiClient.post('/auth/refresh', undefined, { skipAuth: true })

    expect(authHeader(requests[0])).toBeFalsy()
  })

  it('renews an expired access token once and repeats the request', async () => {
    const requests = fakeServer((config) =>
      authHeader(config) === 'Bearer new-token' ? { status: 200, data: ['pump'] } : { status: 401 },
    )
    refresh.mockImplementation(async () => {
      token = 'new-token'
      return true
    })

    const response = await apiClient.get('/equipment')

    expect(response.data).toEqual(['pump'])
    expect(refresh).toHaveBeenCalledOnce()
    expect(requests.map(authHeader)).toEqual(['Bearer old-token', 'Bearer new-token'])
  })

  it('gives up when the session cannot be renewed', async () => {
    fakeServer(() => ({
      status: 401,
      data: { code: 'AUTHENTICATION_REQUIRED', detail: 'Log in to continue.' },
    }))
    refresh.mockResolvedValue(false)

    await expect(apiClient.get('/equipment')).rejects.toMatchObject({
      status: 401,
      code: 'AUTHENTICATION_REQUIRED',
    })
    expect(refresh).toHaveBeenCalledOnce()
  })

  it('does not loop when the repeated request is rejected again', async () => {
    const requests = fakeServer(() => ({ status: 401 }))
    refresh.mockResolvedValue(true)

    await expect(apiClient.get('/equipment')).rejects.toBeInstanceOf(ApiError)
    expect(requests).toHaveLength(2)
    expect(refresh).toHaveBeenCalledOnce()
  })

  it('reads the problem of a file that could not be downloaded', async () => {
    const problem = { code: 'REPORT_TOO_LARGE', detail: 'Too many rows.' }
    fakeServer(() => ({ status: 422, data: new Blob([JSON.stringify(problem)]) }))

    await expect(apiClient.get('/reports/downtime')).rejects.toMatchObject({
      status: 422,
      code: 'REPORT_TOO_LARGE',
      message: 'Too many rows.',
    })

    fakeServer(() => ({ status: 502, data: new Blob(['<html>Bad gateway</html>']) }))
    await expect(apiClient.get('/reports/downtime')).rejects.toMatchObject({
      status: 502,
      code: 'UNKNOWN_ERROR',
    })
  })

  it('does not try to renew the session for other errors', async () => {
    fakeServer(() => ({ status: 403, data: { code: 'ACCESS_DENIED', detail: 'No.' } }))

    await expect(apiClient.get('/admin')).rejects.toMatchObject({
      status: 403,
      code: 'ACCESS_DENIED',
    })
    expect(refresh).not.toHaveBeenCalled()
  })
})
