import { createRouter, createWebHashHistory } from 'vue-router'

import { useAuthStore } from '@/stores/auth'
import ChatView from '@/views/ChatView.vue'
import HomeView from '@/views/HomeView.vue'
import KnowledgeView from '@/views/KnowledgeView.vue'
import LoginView from '@/views/LoginView.vue'
import MemoryView from '@/views/MemoryView.vue'
import ScheduleView from '@/views/ScheduleView.vue'
import SettingsView from '@/views/SettingsView.vue'

/**
 * 路由表。
 *
 * 用 hash 模式（地址形如 /#/settings）：刷新和直达深层页面时不需要后端做转发配置。
 * 未登录一律跳到登录页；已登录再访问登录页则回首页。
 */
const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/login', name: 'login', component: LoginView },
    { path: '/', name: 'home', component: HomeView },
    { path: '/chat', name: 'chat', component: ChatView },
    { path: '/knowledge', name: 'knowledge', component: KnowledgeView },
    { path: '/memory', name: 'memory', component: MemoryView },
    { path: '/schedule', name: 'schedule', component: ScheduleView },
    { path: '/settings', name: 'settings', component: SettingsView },
  ],
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (!auth.initialized) {
    await auth.loadMe()
  }
  if (!auth.user && to.name !== 'login') {
    return { name: 'login' }
  }
  if (auth.user && to.name === 'login') {
    return { name: 'home' }
  }
  return true
})

export default router
