import { afterEach, describe, expect, it, vi } from 'vitest'

import { ApiError, fetchHealth } from '@/api/client'

function mockFetch(response: Partial<Response> & { json?: () => Promise<unknown> }) {
  const fetchMock = vi.fn().mockResolvedValue(response)
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

describe('fetchHealth', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('解析后端返回的健康信息', async () => {
    const fetchMock = mockFetch({
      ok: true,
      json: () => Promise.resolve({ status: 'ok', name: 'a1ex', version: '0.0.1' }),
    })

    const health = await fetchHealth()

    expect(health).toEqual({ status: 'ok', name: 'a1ex', version: '0.0.1' })
    expect(fetchMock).toHaveBeenCalledWith('/api/health', { headers: { Accept: 'application/json' } })
  })

  it('非 2xx 时抛出带状态码的 ApiError', async () => {
    mockFetch({ ok: false, status: 500, json: () => Promise.resolve({}) })

    await expect(fetchHealth()).rejects.toBeInstanceOf(ApiError)
    await expect(fetchHealth()).rejects.toThrow('HTTP 500')
  })
})
