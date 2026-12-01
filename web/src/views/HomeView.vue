<script setup lang="ts">
import { computed, onMounted } from 'vue'

import { useAppStore } from '@/stores/app'

// 组件挂载后立刻问一次后端，相当于在 @PostConstruct 里发一次请求
const app = useAppStore()
onMounted(() => {
  void app.refreshHealth()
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
    </el-descriptions>

    <el-alert v-if="app.error" class="health-error" type="error" :title="app.error" :closable="false" />
  </el-card>
</template>

<style scoped>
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
</style>
