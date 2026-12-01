import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

import {
  addWorkspace as addWorkspaceApi,
  clearApiKey as clearApiKeyApi,
  fetchSettings,
  removeWorkspace as removeWorkspaceApi,
  saveApiKey as saveApiKeyApi,
  saveModel as saveModelApi,
  switchDataDirectory as switchDataDirectoryApi,
  testConnection as testConnectionApi,
  type ConnectionTestResult,
  type SettingsView,
} from '@/api/client'

/**
 * 设置页状态。
 *
 * 每个操作都把后端返回的完整设置重新放进 `settings`，界面因此总是显示服务端的真实状态，
 * 不做本地猜测——这和 Spring 里「改完再查一次」是一个思路。
 */
export const useSettingsStore = defineStore('settings', () => {
  const settings = ref<SettingsView | null>(null)
  const loading = ref(false)
  const error = ref<string | null>(null)
  const testResult = ref<ConnectionTestResult | null>(null)
  const testing = ref(false)

  /** 还没有配置 Key 时需要引导用户去设置页。 */
  const needsSetup = computed(() => settings.value !== null && !settings.value.apiKeyConfigured)

  function fail(cause: unknown) {
    error.value = cause instanceof Error ? cause.message : String(cause)
  }

  async function load(): Promise<void> {
    loading.value = true
    error.value = null
    try {
      settings.value = await fetchSettings()
    } catch (cause) {
      fail(cause)
    } finally {
      loading.value = false
    }
  }

  async function saveModel(baseUrl: string, modelName: string): Promise<boolean> {
    error.value = null
    try {
      settings.value = await saveModelApi(baseUrl, modelName)
      return true
    } catch (cause) {
      fail(cause)
      return false
    }
  }

  async function saveApiKey(apiKey: string): Promise<boolean> {
    error.value = null
    try {
      settings.value = await saveApiKeyApi(apiKey)
      return true
    } catch (cause) {
      fail(cause)
      return false
    }
  }

  async function clearApiKey(): Promise<void> {
    error.value = null
    try {
      settings.value = await clearApiKeyApi()
    } catch (cause) {
      fail(cause)
    }
  }

  async function testConnection(): Promise<void> {
    testing.value = true
    testResult.value = null
    try {
      testResult.value = await testConnectionApi()
    } catch (cause) {
      fail(cause)
    } finally {
      testing.value = false
    }
  }

  async function addWorkspace(path: string): Promise<boolean> {
    error.value = null
    try {
      const result = await addWorkspaceApi(path)
      if (settings.value) {
        settings.value = { ...settings.value, workspaces: result.workspaces }
      }
      return true
    } catch (cause) {
      fail(cause)
      return false
    }
  }

  async function removeWorkspace(path: string): Promise<void> {
    error.value = null
    try {
      const result = await removeWorkspaceApi(path)
      if (settings.value) {
        settings.value = { ...settings.value, workspaces: result.workspaces }
      }
    } catch (cause) {
      fail(cause)
    }
  }

  async function switchDataDirectory(path: string): Promise<boolean> {
    error.value = null
    try {
      await switchDataDirectoryApi(path)
      return true
    } catch (cause) {
      fail(cause)
      return false
    }
  }

  return {
    settings,
    loading,
    error,
    testResult,
    testing,
    needsSetup,
    load,
    saveModel,
    saveApiKey,
    clearApiKey,
    testConnection,
    addWorkspace,
    removeWorkspace,
    switchDataDirectory,
  }
})
