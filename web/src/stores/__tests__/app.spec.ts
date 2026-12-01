import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

import { fetchHealth } from '@/api/client'
import { useAppStore } from '@/stores/app'

vi.mock('@/api/client', () => ({
  fetchHealth: vi.fn(),
}))

const fetchHealthMock = vi.mocked(fetchHealth)

describe('app store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    fetchHealthMock.mockReset()
  })

  it('成功时记录健康信息并结束加载态', async () => {
    fetchHealthMock.mockResolvedValue({ status: 'ok', name: 'a1ex', version: '0.0.1' })

    const store = useAppStore()
    const pending = store.refreshHealth()

    expect(store.loading).toBe(true)
    await pending

    expect(store.loading).toBe(false)
    expect(store.error).toBeNull()
    expect(store.health?.version).toBe('0.0.1')
  })

  it('失败时清空健康信息并记录错误', async () => {
    fetchHealthMock.mockRejectedValue(new Error('拒绝连接'))

    const store = useAppStore()
    await store.refreshHealth()

    expect(store.loading).toBe(false)
    expect(store.health).toBeNull()
    expect(store.error).toBe('拒绝连接')
  })
})
