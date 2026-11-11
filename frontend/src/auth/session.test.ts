import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'
import { describe, expect, it, vi } from 'vitest'
import { testUser, tokenResponse } from '../test/utils'
import { authApi } from './authApi'
import { session } from './session'

function problem(status: number, code: string): AxiosError {
  const config = { headers: new AxiosHeaders() }
  const response = { status, data: { code, detail: code }, statusText: '', headers: {}, config }
  return new AxiosError('failed', 'ERR_BAD_RESPONSE', config, null, response as AxiosResponse)
}

describe('session', () => {
  describe('login', () => {
    it('keeps the access token in memory only', async () => {
      vi.spyOn(authApi, 'login').mockResolvedValue(tokenResponse(testUser(), 'secret-access-token'))

      await session.login('tech@example.com', 'pw')

      expect(session.getAccessToken()).toBe('secret-access-token')
      expect(session.getState()).toMatchObject({ status: 'authenticated', user: testUser() })
      const stored = JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage })
      expect(stored).not.toContain('secret-access-token')
      expect(document.cookie).not.toContain('secret-access-token')
    })

    it('reports the backend message when login fails', async () => {
      vi.spyOn(authApi, 'login').mockRejectedValue(problem(401, 'INVALID_CREDENTIALS'))

      await expect(session.login('tech@example.com', 'wrong')).rejects.toMatchObject({
        code: 'INVALID_CREDENTIALS',
      })
      expect(session.getAccessToken()).toBeNull()
    })
  })

  describe('restore after page load', () => {
    it('continues the session from the refresh cookie', async () => {
      vi.spyOn(authApi, 'refresh').mockResolvedValue(tokenResponse())

      await expect(session.restore()).resolves.toBe(true)

      expect(session.getState().status).toBe('authenticated')
    })

    it('shows the login page when there is no session, without an "ended" message', async () => {
      vi.spyOn(authApi, 'refresh').mockRejectedValue(problem(401, 'INVALID_REFRESH_TOKEN'))

      await expect(session.restore()).resolves.toBe(false)

      expect(session.getState()).toMatchObject({ status: 'anonymous', endedReason: null })
    })
  })

  describe('background renewal', () => {
    it('renews the access token a minute before it expires', async () => {
      vi.useFakeTimers()
      vi.spyOn(authApi, 'login').mockResolvedValue(tokenResponse(testUser(), 'first'))
      const refresh = vi
        .spyOn(authApi, 'refresh')
        .mockResolvedValue(tokenResponse(testUser(), 'second'))
      await session.login('tech@example.com', 'pw')

      await vi.advanceTimersByTimeAsync(899_000 - 60_000)
      expect(refresh).not.toHaveBeenCalled()

      await vi.advanceTimersByTimeAsync(1_000)
      expect(refresh).toHaveBeenCalledOnce()
      expect(session.getAccessToken()).toBe('second')
    })

    it('ends the session with a message when renewal fails', async () => {
      vi.useFakeTimers()
      vi.spyOn(authApi, 'login').mockResolvedValue(tokenResponse())
      vi.spyOn(authApi, 'refresh').mockRejectedValue(problem(401, 'REFRESH_TOKEN_REUSED'))
      await session.login('tech@example.com', 'pw')

      await vi.advanceTimersByTimeAsync(900_000)

      expect(session.getAccessToken()).toBeNull()
      expect(session.getState()).toMatchObject({ status: 'anonymous', endedReason: 'expired' })
    })
  })

  describe('refresh', () => {
    it('uses the refresh token only once when several requests need a new token at the same time', async () => {
      let resolve!: (value: ReturnType<typeof tokenResponse>) => void
      const refresh = vi
        .spyOn(authApi, 'refresh')
        .mockReturnValue(new Promise((r) => (resolve = r)))

      const results = Promise.all([session.refresh(), session.refresh(), session.refresh()])
      resolve(tokenResponse())

      await expect(results).resolves.toEqual([true, true, true])
      expect(refresh).toHaveBeenCalledOnce()
    })

    it('retries once when another tab renewed the session at the same moment', async () => {
      vi.useFakeTimers()
      const refresh = vi
        .spyOn(authApi, 'refresh')
        .mockRejectedValueOnce(problem(401, 'REFRESH_TOKEN_ROTATED'))
        .mockResolvedValueOnce(tokenResponse(testUser(), 'from-retry'))

      const result = session.refresh()
      await vi.advanceTimersByTimeAsync(500)

      await expect(result).resolves.toBe(true)
      expect(refresh).toHaveBeenCalledTimes(2)
      expect(session.getAccessToken()).toBe('from-retry')
    })
  })

  describe('logout', () => {
    it('forgets the token even when the server cannot be reached', async () => {
      vi.spyOn(authApi, 'login').mockResolvedValue(tokenResponse())
      vi.spyOn(authApi, 'logout').mockRejectedValue(new AxiosError('Network Error', 'ERR_NETWORK'))
      await session.login('tech@example.com', 'pw')

      await session.logout()

      expect(session.getAccessToken()).toBeNull()
      expect(session.getState()).toMatchObject({ status: 'anonymous', endedReason: null })
    })
  })

  it('notifies subscribers when the session changes', async () => {
    const listener = vi.fn()
    session.subscribe(listener)
    vi.spyOn(authApi, 'login').mockResolvedValue(tokenResponse())

    await session.login('tech@example.com', 'pw')

    expect(listener).toHaveBeenCalled()
  })
})
