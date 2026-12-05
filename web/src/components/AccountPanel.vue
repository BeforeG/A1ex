<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'

import { changePassword } from '@/api/account'
import { useAuthStore } from '@/stores/auth'

/** 当前账号：修改密码（改完所有会话失效，需要重新登录）。 */
const router = useRouter()
const auth = useAuthStore()

const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const submitting = ref(false)

async function onSubmit(): Promise<void> {
  if (!oldPassword.value) {
    ElMessage.warning('请填写原密码')
    return
  }
  if (newPassword.value.length < 8) {
    ElMessage.warning('新密码至少 8 位')
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  submitting.value = true
  try {
    await changePassword(oldPassword.value, newPassword.value)
    await auth.logout()
    ElMessage.success('密码已修改，请重新登录')
    await router.push('/login')
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : String(cause))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-card class="block" shadow="never">
    <template #header>账号</template>
    <el-form label-width="90px">
      <el-form-item label="登录名">
        <span class="username">{{ auth.user?.username }}</span>
      </el-form-item>
      <el-form-item label="原密码">
        <el-input v-model="oldPassword" type="password" show-password autocomplete="current-password" />
      </el-form-item>
      <el-form-item label="新密码">
        <el-input
          v-model="newPassword"
          type="password"
          show-password
          placeholder="至少 8 位"
          autocomplete="new-password"
        />
      </el-form-item>
      <el-form-item label="确认新密码">
        <el-input
          v-model="confirmPassword"
          type="password"
          show-password
          autocomplete="new-password"
        />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :loading="submitting" @click="onSubmit">修改密码</el-button>
      </el-form-item>
    </el-form>
  </el-card>
</template>

<style scoped>
.username {
  color: #606266;
}
</style>
