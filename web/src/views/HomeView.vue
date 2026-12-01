<script setup lang="ts">
import { computed, onMounted } from 'vue'

import { useAppStore } from '@/stores/app'
import { useSettingsStore } from '@/stores/settings'

// 组件挂载后立刻问一次后端，相当于在 @PostConstruct 里发一次请求
const app = useAppStore()
const settings = useSettingsStore()

onMounted(() => {
  void app.refreshHealth()
  void settings.load()
})

// 把「检查中 / 正常 / 无法连接」收敛成一个标签，避免模板里三个分支各写一个组件
const statusTag = computed<{ type: 'info' | 'success' | 'danger'; text: string }>(() => {
  if (app.health) {
    return { type: 'success', text: '正常' }
  }
  if (app.error) {
    return { type: 'danger', text: '无法连接' }
  }
  return { type: 'info', text: '检查中' }
})
</script>

<template>
  <el-alert
    v-if="settings.needsSetup"
    class="setup"
    type="warning"
    :closable="false"
    show-icon
    title="还没有配置 API Key"
    description="去「设置」页填入模型接口地址与 Key，测试连接通过后就能开始对话。"
  >
    <router-link to="/settings">
      <el-button type="primary" size="small">去设置</el-button>
    </router-link>
  </el-alert>

  <el-card class="health-card" shadow="never">
    <template #header>
      <div class="card-header">
        <span>后端连接</span>
        <el-button size="small" :loading="app.loading" @click="app.refreshHealth()">重新检查</el-button>
      </div>
    </template>

    <el-descriptions :column="1" border>
      <el-descriptions-item label="状态">
        <el-tag :type="statusTag.type">{{ statusTag.text }}</el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="服务名">{{ app.health?.name ?? '—' }}</el-descriptions-item>
      <el-descriptions-item label="版本">{{ app.health?.version ?? '—' }}</el-descriptions-item>
      <el-descriptions-item label="数据目录">
        <span class="path">{{ settings.settings?.dataDir ?? '—' }}</span>
      </el-descriptions-item>
    </el-descriptions>

    <el-alert v-if="app.error" class="health-error" type="error" :title="app.error" :closable="false" />
  </el-card>
</template>

<style scoped>
.setup {
  max-width: 560px;
  margin-bottom: 16px;
}

.health-card {
  max-width: 560px;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.health-error {
  margin-top: 16px;
}

.path {
  word-break: break-all;
}
</style>
