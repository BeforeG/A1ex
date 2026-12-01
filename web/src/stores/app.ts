import { ref } from 'vue'
import { defineStore } from 'pinia'

import { fetchHealth, type HealthResponse } from '@/api/client'

/**
 * 应用级状态。
 *
 * 用 Pinia 的 setup 写法：一组 ref 就是状态（相当于 Spring 里的单例 Bean 字段），
 * 返回出去的函数就是可被组件调用的方法。
 */
export const useAppStore = defineStore('app', () => {
  const health = ref<HealthResponse | null>(null)
  const loading = ref(false)
  const error = ref<string | null>(null)

  /** 向后端查询健康状态；失败时记录错误信息而不是抛给界面。 */
  async function refreshHealth(): Promise<void> {
    loading.value = true
    error.value = null
    try {
      health.value = await fetchHealth()
    } catch (cause) {
      health.value = null
      error.value = cause instanceof Error ? cause.message : String(cause)
    } finally {
      loading.value = false
    }
  }

  return { health, loading, error, refreshHealth }
})
