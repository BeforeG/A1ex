import { ref } from 'vue'
import { defineStore } from 'pinia'

import {
  fetchMe,
  login as loginApi,
  logout as logoutApi,
  register as registerApi,
  type AuthUser,
} from '@/api/auth'

/**
 * 登录状态。
 *
 * 页面刷新后靠 `/api/auth/me` 恢复登录态；没登录跳登录页，登录后跳首页。
 */
export const useAuthStore = defineStore('auth', () => {
  const user = ref<AuthUser | null>(null)
  const initialized = ref(false)
  const error = ref<string | null>(null)

  function describe(cause: unknown): string {
    return cause instanceof Error ? cause.message : String(cause)
  }

  /** 读取当前登录用户；未登录时 user 为 null。 */
  async function loadMe(): Promise<void> {
    try {
      user.value = await fetchMe()
    } catch {
      user.value = null
    } finally {
      initialized.value = true
    }
  }

  async function login(username: string, password: string): Promise<boolean> {
    error.value = null
    try {
      const result = await loginApi(username, password)
      user.value = result.user
      return true
    } catch (cause) {
      error.value = describe(cause)
      return false
    }
  }

  async function register(
    username: string,
    password: string,
    displayName?: string,
  ): Promise<boolean> {
    error.value = null
    try {
      const result = await registerApi(username, password, displayName)
      user.value = result.user
      return true
    } catch (cause) {
      error.value = describe(cause)
      return false
    }
  }

  async function logout(): Promise<void> {
    try {
      await logoutApi()
    } catch {
      // 会话可能已经过期，忽略
    } finally {
      user.value = null
    }
  }

  return { user, initialized, error, loadMe, login, register, logout }
})
