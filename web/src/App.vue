<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'

import { exitApp } from '@/api/client'
import {
  listNotifications,
  markAllRead,
  markRead,
  type NotificationItem,
} from '@/api/notification'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const isActive = (name: string) => route.name === name

/** 退出登录：清服务端会话、回登录页。 */
async function onLogout(): Promise<void> {
  await auth.logout()
  await router.push('/login')
  ElMessage.success('已退出登录')
}

/** 通知：未读数显示在铃铛角标上，点开是最近的通知列表。 */
const unread = ref(0)
const notifications = ref<NotificationItem[]>([])
const noticeVisible = ref(false)

async function refreshNotifications(): Promise<void> {
  try {
    const result = await listNotifications()
    unread.value = result.unread
    notifications.value = result.notifications
  } catch {
    // 通知不是关键路径，读不到就保持安静
  }
}

onMounted(refreshNotifications)

async function openNotifications(): Promise<void> {
  await refreshNotifications()
  noticeVisible.value = true
}

async function onRead(item: NotificationItem): Promise<void> {
  if (item.read) {
    return
  }
  try {
    await markRead(item.id)
    await refreshNotifications()
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : String(cause))
  }
}

async function onReadAll(): Promise<void> {
  try {
    await markAllRead()
    await refreshNotifications()
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : String(cause))
  }
}

/** 退出应用：先确认，再让后端关闭；窗口会随进程结束而关闭。 */
async function onExit(): Promise<void> {
  try {
    await ElMessageBox.confirm('确定退出 A1ex？正在进行的回答会中断。', '退出应用', {
      type: 'warning',
      confirmButtonText: '退出',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await exitApp()
    ElMessage.success('应用正在退出，可以关闭这个窗口了')
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : String(cause))
  }
}
</script>

<template>
  <el-container class="layout">
    <el-header v-if="auth.user" class="layout-header">
      <span class="logo">A1ex</span>
      <span class="subtitle">本地个人智能体</span>
      <nav class="nav">
        <RouterLink :class="{ active: isActive('home') }" to="/">首页</RouterLink>
        <RouterLink :class="{ active: isActive('chat') }" to="/chat">对话</RouterLink>
        <RouterLink :class="{ active: isActive('knowledge') }" to="/knowledge">知识库</RouterLink>
        <RouterLink :class="{ active: isActive('memory') }" to="/memory">记忆</RouterLink>
        <RouterLink :class="{ active: isActive('schedule') }" to="/schedule">定时</RouterLink>
        <RouterLink :class="{ active: isActive('settings') }" to="/settings">设置</RouterLink>
        <el-badge :value="unread" :hidden="unread === 0" class="bell">
          <el-button size="small" text @click="openNotifications">通知</el-button>
        </el-badge>
        <span class="user">{{ auth.user?.displayName }}</span>
        <el-button class="exit" size="small" text @click="onLogout">退出登录</el-button>
        <el-button size="small" text type="danger" @click="onExit">退出应用</el-button>
      </nav>
    </el-header>
    <el-main>
      <RouterView />
    </el-main>

    <el-dialog v-model="noticeVisible" title="通知" width="560px">
      <el-empty v-if="notifications.length === 0" description="还没有通知" :image-size="60" />
      <div
        v-for="item in notifications"
        :key="item.id"
        class="notice"
        :class="{ unread: !item.read }"
        @click="onRead(item)"
      >
        <div class="notice-head">
          <span class="notice-title">{{ item.title }}</span>
          <el-tag v-if="!item.read" size="small" type="warning">未读</el-tag>
        </div>
        <div class="notice-body">{{ item.body }}</div>
        <div class="notice-time">{{ item.createdAt }}</div>
      </div>
      <template #footer>
        <el-button @click="noticeVisible = false">关闭</el-button>
        <el-button type="primary" @click="onReadAll">全部已读</el-button>
      </template>
    </el-dialog>
  </el-container>
</template>

<style scoped>
.layout {
  min-height: 100vh;
}

.layout-header {
  display: flex;
  align-items: center;
  gap: 12px;
  background-color: #ffffff;
  border-bottom: 1px solid #e4e7ed;
}

.logo {
  font-size: 20px;
  font-weight: 600;
}

.subtitle {
  color: #909399;
  font-size: 13px;
}

.nav {
  display: flex;
  gap: 16px;
  margin-left: auto;
}

.nav a {
  color: #606266;
  text-decoration: none;
  font-size: 14px;
  padding: 4px 2px;
  border-bottom: 2px solid transparent;
}

.nav a.active {
  color: #409eff;
  border-bottom-color: #409eff;
}

.nav {
  align-items: center;
}

.exit {
  margin-left: 4px;
}

.bell {
  margin-right: 4px;
}

.user {
  color: #606266;
  font-size: 13px;
}

.notice {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 8px;
  border-bottom: 1px solid #f0f2f5;
  cursor: pointer;
}

.notice.unread {
  background: #fdf6ec;
}

.notice-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.notice-title {
  font-weight: 600;
}

.notice-body {
  color: #606266;
  font-size: 13px;
}

.notice-time {
  color: #c0c4cc;
  font-size: 12px;
}
</style>
