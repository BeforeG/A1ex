<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'

import { useAuthStore } from '@/stores/auth'

/** 登录 / 注册页：第一个注册的账号会自动成为管理员。 */
const router = useRouter()
const auth = useAuthStore()

const activeTab = ref<'login' | 'register'>('login')
const username = ref('')
const password = ref('')
const displayName = ref('')
const submitting = ref(false)

async function onSubmit(): Promise<void> {
  if (submitting.value) {
    return
  }
  submitting.value = true
  try {
    const ok =
      activeTab.value === 'login'
        ? await auth.login(username.value.trim(), password.value)
        : await auth.register(username.value.trim(), password.value, displayName.value.trim())
    if (ok) {
      ElMessage.success(activeTab.value === 'login' ? '登录成功' : '注册成功')
      await router.push('/')
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="login">
    <div class="card">
      <div class="brand">A1ex</div>
      <div class="subtitle">本地个人智能体 · 每个账号的数据互相隔离</div>

      <el-tabs v-model="activeTab" class="tabs">
        <el-tab-pane label="登录" name="login" />
        <el-tab-pane label="注册" name="register" />
      </el-tabs>

      <el-alert v-if="auth.error" type="error" :title="auth.error" :closable="false" show-icon />
      <p v-if="activeTab === 'register'" class="hint">
        第一个注册的账号会成为管理员；之后注册的都是普通用户。
      </p>

      <el-form label-width="72px" @submit.prevent="onSubmit">
        <el-form-item label="用户名">
          <el-input v-model="username" placeholder="3～32 位字母、数字或 _ . -" />
        </el-form-item>
        <el-form-item v-if="activeTab === 'register'" label="显示名">
          <el-input v-model="displayName" placeholder="可选" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="password"
            type="password"
            show-password
            placeholder="至少 8 位"
            @keydown.enter.prevent="onSubmit"
          />
        </el-form-item>
      </el-form>

      <el-button
        type="primary"
        class="submit"
        :loading="submitting"
        @click="onSubmit"
      >
        {{ activeTab === 'login' ? '登录' : '注册并登录' }}
      </el-button>
    </div>
  </div>
</template>

<style scoped>
.login {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f5f7fa;
}

.card {
  width: 420px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  background: #ffffff;
  border: 1px solid #e4e7ed;
  border-radius: 8px;
  padding: 28px 32px;
}

.brand {
  font-size: 26px;
  font-weight: 700;
  text-align: center;
}

.subtitle {
  color: #909399;
  font-size: 13px;
  text-align: center;
}

.tabs {
  margin-top: 8px;
}

.hint {
  margin: 0;
  color: #909399;
  font-size: 12px;
}

.submit {
  width: 100%;
}
</style>
