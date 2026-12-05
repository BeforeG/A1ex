<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'

import { listUsers, resetUserPassword, setUserEnabled, type AdminUser } from '@/api/admin'
import { useAuthStore } from '@/stores/auth'

/** 管理员：用户列表、启用/停用、重置密码。 */
const auth = useAuthStore()

const users = ref<AdminUser[]>([])
const loading = ref(false)
const busyId = ref<string | null>(null)
const resetVisible = ref(false)
const resetTarget = ref<AdminUser | null>(null)
const resetPassword = ref('')

async function reload(): Promise<void> {
  loading.value = true
  try {
    users.value = await listUsers()
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : String(cause))
  } finally {
    loading.value = false
  }
}

onMounted(reload)

async function onToggle(row: AdminUser, enabled: boolean): Promise<void> {
  busyId.value = row.id
  try {
    const updated = await setUserEnabled(row.id, enabled)
    row.enabled = updated.enabled
    ElMessage.success(enabled ? '账号已启用' : '账号已停用')
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : String(cause))
    await reload()
  } finally {
    busyId.value = null
  }
}

function openReset(row: AdminUser): void {
  resetTarget.value = row
  resetPassword.value = ''
  resetVisible.value = true
}

async function onReset(): Promise<void> {
  if (!resetTarget.value) {
    return
  }
  if (resetPassword.value.length < 8) {
    ElMessage.warning('新密码至少 8 位')
    return
  }
  try {
    await resetUserPassword(resetTarget.value.id, resetPassword.value)
    ElMessage.success('密码已重置，该账号需要重新登录')
    resetVisible.value = false
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : String(cause))
  }
}
</script>

<template>
  <el-card class="block" shadow="never">
    <template #header>
      <div class="header">
        <span>用户管理</span>
        <el-button size="small" @click="reload">刷新</el-button>
      </div>
    </template>

    <el-table v-loading="loading" :data="users" size="small">
      <el-table-column prop="username" label="登录名" min-width="120" />
      <el-table-column prop="displayName" label="显示名" min-width="110" />
      <el-table-column label="角色" width="90">
        <template #default="{ row }">
          <el-tag :type="row.role === 'admin' ? 'danger' : 'info'" size="small">
            {{ row.role === 'admin' ? '管理员' : '用户' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-switch
            :model-value="row.enabled"
            :loading="busyId === row.id"
            :disabled="row.id === auth.user?.id"
            @change="(value: boolean) => onToggle(row, value)"
          />
        </template>
      </el-table-column>
      <el-table-column prop="lastLoginAt" label="最近登录" min-width="170" />
      <el-table-column label="操作" width="110">
        <template #default="{ row }">
          <el-button size="small" text type="primary" @click="openReset(row)">重置密码</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="resetVisible" title="重置密码" width="420px">
      <p class="hint">
        给「{{ resetTarget?.username }}」设置新密码，该账号所有会话会立即失效。
      </p>
      <el-input v-model="resetPassword" type="password" show-password placeholder="至少 8 位" />
      <template #footer>
        <el-button @click="resetVisible = false">取消</el-button>
        <el-button type="primary" @click="onReset">确认重置</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<style scoped>
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.hint {
  margin: 0 0 12px;
  color: #909399;
  font-size: 13px;
}
</style>
