import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

import {
  addWorkspace,
  clearApiKey,
  fetchSettings,
  saveApiKey,
  saveModel,
  switchDataDirectory,
  testConnection,
} from '@/api/client'
import { useSettingsStore } from '@/stores/settings'

vi.mock('@/api/client', () => ({
  fetchSettings: vi.fn(),
  saveModel: vi.fn(),
  saveApiKey: vi.fn(),
  clearApiKey: vi.fn(),
  testConnection: vi.fn(),
  addWorkspace: vi.fn(),
  removeWorkspace: vi.fn(),
  switchDataDirectory: vi.fn(),
}))

const settings = {
  configDir: 'C:\\Users\\me\\.a1ex',
  dataDir: 'D:\\A1ex 数据',
  dataDirUnderCloudSync: false,
  baseUrl: 'https://api.deepseek.com',
  modelName: 'deepseek-flash',
  apiKeyConfigured: false,
  apiKeyMasked: null,
  workspaces: [],
  wizardCompleted: false,
}

describe('settings store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(fetchSettings).mockReset()
    vi.mocked(saveModel).mockReset()
    vi.mocked(saveApiKey).mockReset()
    vi.mocked(clearApiKey).mockReset()
    vi.mocked(testConnection).mockReset()
    vi.mocked(addWorkspace).mockReset()
    vi.mocked(switchDataDirectory).mockReset()
  })

  it('加载后得到设置，并根据是否配置 Key 判断要不要引导', async () => {
    vi.mocked(fetchSettings).mockResolvedValue(settings)

    const store = useSettingsStore()
    await store.load()

    expect(store.settings?.dataDir).toBe('D:\\A1ex 数据')
    expect(store.needsSetup).toBe(true)
  })

  it('保存 Key 后切换为已配置', async () => {
    vi.mocked(fetchSettings).mockResolvedValue(settings)
    vi.mocked(saveApiKey).mockResolvedValue({
      ...settings,
      apiKeyConfigured: true,
      apiKeyMasked: 'sk-1…klmn',
      wizardCompleted: true,
    })

    const store = useSettingsStore()
    await store.load()
    const ok = await store.saveApiKey('sk-1234567890abcdefghijklmn')

    expect(ok).toBe(true)
    expect(store.settings?.apiKeyConfigured).toBe(true)
    expect(store.needsSetup).toBe(false)
  })

  it('保存失败时记录错误且不改状态', async () => {
    vi.mocked(fetchSettings).mockResolvedValue(settings)
    vi.mocked(saveModel).mockRejectedValue(new Error('接口地址必须以 http:// 或 https:// 开头'))

    const store = useSettingsStore()
    await store.load()
    const ok = await store.saveModel('ftp://x', 'm')

    expect(ok).toBe(false)
    expect(store.error).toContain('http://')
    expect(store.settings?.baseUrl).toBe('https://api.deepseek.com')
  })

  it('测试连接把结果分类放进 testResult', async () => {
    vi.mocked(fetchSettings).mockResolvedValue(settings)
    vi.mocked(testConnection).mockResolvedValue({
      status: 'INVALID_KEY',
      message: 'API Key 无效或没有权限（HTTP 401）',
      httpStatus: 401,
    })

    const store = useSettingsStore()
    await store.load()
    await store.testConnection()

    expect(store.testResult?.status).toBe('INVALID_KEY')
    expect(store.testing).toBe(false)
  })

  it('加入工作区后列表更新', async () => {
    vi.mocked(fetchSettings).mockResolvedValue(settings)
    vi.mocked(addWorkspace).mockResolvedValue({ workspaces: ['D:\\工作区'] })

    const store = useSettingsStore()
    await store.load()
    await store.addWorkspace('D:\\工作区')

    expect(store.settings?.workspaces).toEqual(['D:\\工作区'])
  })

  it('切换数据目录成功返回 true，失败返回 false 并给出原因', async () => {
    vi.mocked(fetchSettings).mockResolvedValue(settings)
    vi.mocked(switchDataDirectory).mockResolvedValue({
      dataDir: 'E:\\新数据',
      restartRequired: true,
      filesCopied: 3,
      bytesCopied: 1024,
    })

    const store = useSettingsStore()
    await store.load()
    expect(await store.switchDataDirectory('E:\\新数据')).toBe(true)

    vi.mocked(switchDataDirectory).mockRejectedValue(new Error('目标目录里已经有 agent.db'))
    expect(await store.switchDataDirectory('E:\\新数据')).toBe(false)
    expect(store.error).toContain('agent.db')
  })

  it('删除 Key 后回到未配置', async () => {
    vi.mocked(fetchSettings).mockResolvedValue({ ...settings, apiKeyConfigured: true })
    vi.mocked(clearApiKey).mockResolvedValue(settings)

    const store = useSettingsStore()
    await store.load()
    await store.clearApiKey()

    expect(store.settings?.apiKeyConfigured).toBe(false)
  })
})
