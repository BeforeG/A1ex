<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { storeToRefs } from 'pinia'
import { ElMessage } from 'element-plus'

import DirectoryPicker from '@/components/DirectoryPicker.vue'
import AccountPanel from '@/components/AccountPanel.vue'
import AdminUsersPanel from '@/components/AdminUsersPanel.vue'
import { useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'

const store = useSettingsStore()
const auth = useAuthStore()
const isAdmin = computed(() => auth.user?.role === 'admin')
// 用 storeToRefs 取状态，模板里就能按普通字段写（Volar 会自动拆 ref）
const { settings: view, error, testing, testResult } = storeToRefs(store)

const baseUrl = ref('')
const modelName = ref('')
const apiKey = ref('')

const dataDirPicker = ref(false)
const workspacePicker = ref(false)

onMounted(async () => {
  await store.load()
  baseUrl.value = view.value?.baseUrl ?? ''
  modelName.value = view.value?.modelName ?? ''
})

async function onSaveModel(): Promise<void> {
  if (await store.saveModel(baseUrl.value, modelName.value)) {
    ElMessage.success('模型设置已保存')
  }
}

async function onSaveKey(): Promise<void> {
  if (!apiKey.value.trim()) {
    ElMessage.warning('请先填写 API Key')
    return
  }
  if (await store.saveApiKey(apiKey.value.trim())) {
    apiKey.value = ''
    ElMessage.success('API Key 已保存')
  }
}

async function onClearKey(): Promise<void> {
  await store.clearApiKey()
  ElMessage.info('API Key 已删除')
}

async function onTest(): Promise<void> {
  await store.testConnection()
  const result = testResult.value
  if (!result) {
    return
  }
  if (result.status === 'OK') {
    ElMessage.success(result.message)
  } else {
    ElMessage.error(`${result.message}`)
  }
}

const statusTagType = () => {
  const status = testResult.value?.status
  if (status === 'OK') return 'success'
  if (status === 'MISSING_KEY') return 'info'
  return 'danger'
}

async function onPickDataDir(path: string): Promise<void> {
  if (await store.switchDataDirectory(path)) {
    ElMessage.success('数据已复制并校验，重启应用后生效')
    await store.load()
  }
}

async function onPickWorkspace(path: string): Promise<void> {
  if (await store.addWorkspace(path)) {
    ElMessage.success('工作区已加入')
  }
}

async function onRemoveWorkspace(path: string): Promise<void> {
  await store.removeWorkspace(path)
}
</script>

<template>
  <div class="settings">
    <el-alert
      v-if="error"
      class="block"
      type="error"
      :title="error"
      :closable="false"
      show-icon
    />

    <el-card class="block" shadow="never">
      <template #header>模型</template>
      <el-form label-width="120px">
        <el-form-item label="接口地址">
          <el-input v-model="baseUrl" placeholder="https://api.deepseek.com" />
        </el-form-item>
        <el-form-item label="模型名">
          <el-input v-model="modelName" placeholder="deepseek-flash" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="onSaveModel">保存</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card class="block" shadow="never">
      <template #header>API Key</template>
      <el-form label-width="120px">
        <el-form-item label="当前状态">
          <el-tag v-if="view?.apiKeyConfigured" type="success">
            已配置（{{ view?.apiKeyMasked }}）
          </el-tag>
          <el-tag v-else type="info">未配置</el-tag>
        </el-form-item>
        <el-form-item label="填入 Key">
          <el-input
            v-model="apiKey"
            type="password"
            show-password
            placeholder="sk-..."
            autocomplete="off"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="onSaveKey">保存 Key</el-button>
          <el-button @click="onTest" :loading="testing">测试连接</el-button>
          <el-button v-if="view?.apiKeyConfigured" @click="onClearKey">删除 Key</el-button>
        </el-form-item>
        <el-form-item v-if="testResult" label="测试结果">
          <el-tag :type="statusTagType()">{{ testResult.message }}</el-tag>
        </el-form-item>
      </el-form>
      <p class="hint">Key 只保存在本机配置目录，界面只显示掩码，不会回传明文。</p>
    </el-card>

    <el-card class="block" shadow="never">
      <template #header>数据目录</template>
      <p class="path">{{ view?.dataDir ?? '—' }}</p>
      <el-alert
        v-if="view?.dataDirUnderCloudSync"
        type="warning"
        :closable="false"
        title="这个目录在云同步目录里，同步工具可能锁定数据库或产生冲突副本，建议换到本地磁盘。"
      />
      <div class="actions">
        <el-button @click="dataDirPicker = true">更换目录</el-button>
      </div>
      <p class="hint">更换时会先复制并逐个校验文件，成功后才切换；旧目录的数据保留。重启应用后生效。</p>
    </el-card>

    <el-card class="block" shadow="never">
      <template #header>工作区</template>
      <p class="hint">Agent 只能在你授权的工作区里读写文件（M3 的文件工具会用到）。</p>
      <el-table :data="view?.workspaces ?? []" size="small">
        <el-table-column prop="" label="路径">
          <template #default="{ row }">
            <span class="path">{{ row }}</span>
          </template>
        </el-table-column>
        <el-table-column width="100">
          <template #default="{ row }">
            <el-button size="small" text type="danger" @click="onRemoveWorkspace(row)">移除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="actions">
        <el-button @click="workspacePicker = true">添加工作区</el-button>
      </div>
    </el-card>

    <DirectoryPicker
      v-model="dataDirPicker"
      title="选择数据目录"
      :initial-path="view?.dataDir"
      @picked="onPickDataDir"
    />
    <DirectoryPicker v-model="workspacePicker" title="选择工作区" @picked="onPickWorkspace" />

    <AccountPanel />
    <AdminUsersPanel v-if="isAdmin" />
  </div>
</template>

<style scoped>
.settings {
  max-width: 860px;
}

.block {
  margin-bottom: 16px;
}

.path {
  word-break: break-all;
  margin: 0 0 8px;
}

.hint {
  color: #909399;
  font-size: 12px;
  margin: 8px 0 0;
}

.actions {
  margin-top: 8px;
}
</style>
