import { beforeEach, expect, it, vi } from 'vitest'

const values = new Map<string, string>()
beforeEach(() => {
  values.clear()
  vi.resetModules()
  vi.stubGlobal('sessionStorage', {
    getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => { values.set(key, value) },
    removeItem: (key: string) => { values.delete(key) },
  })
})

it('sends the bearer token and removes it when the API rejects the session', async () => {
  const { setSession, auth } = await import('./session')
  setSession({ token: 'test-token', userId: 'u', organizationId: 'o', expiresAt: '2099-01-01T00:00:00Z' })
  const fetchMock = vi.fn().mockResolvedValue({ ok: false, status: 401, json: async () => ({ detail: 'Unauthorized' }) })
  vi.stubGlobal('fetch', fetchMock)

  const { request } = await import('./api')
  await expect(request('/api/organizations')).rejects.toThrow('Unauthorized')
  expect(new Headers(fetchMock.mock.calls[0][1].headers).get('Authorization')).toBe('Bearer test-token')
  expect(auth.session).toBeNull()
  expect(values.has('procureagent-session')).toBe(false)
})
