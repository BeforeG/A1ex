import { createRouter, createWebHashHistory } from 'vue-router'

import ChatView from '@/views/ChatView.vue'
import HomeView from '@/views/HomeView.vue'
import KnowledgeView from '@/views/KnowledgeView.vue'
import MemoryView from '@/views/MemoryView.vue'
import ScheduleView from '@/views/ScheduleView.vue'
import SettingsView from '@/views/SettingsView.vue'

/**
 * 路由表。
 *
 * 用 hash 模式（地址形如 /#/settings）：刷新和直达深层页面时不需要后端做转发配置，
 * 对本地单用户应用足够了。以后要加页面就在这里加一条路由。
 */
const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/', name: 'home', component: HomeView },
    { path: '/chat', name: 'chat', component: ChatView },
    { path: '/knowledge', name: 'knowledge', component: KnowledgeView },
    { path: '/memory', name: 'memory', component: MemoryView },
    { path: '/schedule', name: 'schedule', component: ScheduleView },
    { path: '/settings', name: 'settings', component: SettingsView },
  ],
})

export default router
