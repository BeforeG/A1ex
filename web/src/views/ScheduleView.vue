<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

import {
  createTask,
  deleteTask,
  listRuns,
  listTasks,
  runTask,
  type ScheduledTaskView,
  type TaskRunView,
} from '@/api/schedule'

/** 定时任务页：新建、列表、立即执行、执行记录。 */
const tasks = ref<ScheduledTaskView[]>([])
const loading = ref(false)
const error = ref<string | null>(null)
const runs = ref<TaskRunView[]>([])
const runsTitle = ref('')
const runsVisible = ref(false)

const name = ref('')
const prompt = ref('')
const schedule = ref('0 0 9 * * *')
const timezone = ref('Asia/Shanghai')
const creating = ref(false)

function describeError(cause: unknown): string {
  return cause instanceof Error ? cause.message : String(cause)
}

async function refresh(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    tasks.value = await listTasks()
  } catch (cause) {
    error.value = describeError(cause)
  } finally {
    loading.value = false
  }
}

onMounted(refresh)

async function onCreate(): Promise<void> {
  if (!name.value.trim() || !prompt.value.trim()) {
    ElMessage.warning('名称和提示词不能为空')
    return
  }
  creating.value = true
  error.value = null
  try {
    await createTask({
      name: name.value.trim(),
      prompt: prompt.value.trim(),
      schedule: schedule.value.trim(),
      timezone: timezone.value.trim(),
    })
    name.value = ''
    prompt.value = ''
    await refresh()
    ElMessage.success('已创建')
  } catch (cause) {
    error.value = describeError(cause)
  } finally {
    creating.value = false
  }
}

async function onRun(item: ScheduledTaskView): Promise<void> {
  try {
    const run = await runTask(item.id)
    ElMessage.success(run.status === 'done' ? '执行完成' : '执行失败，见执行记录')
    await refresh()
    await showRuns(item)
  } catch (cause) {
    error.value = describeError(cause)
  }
}

async function onDelete(item: ScheduledTaskView): Promise<void> {
  try {
    await ElMessageBox.confirm(`删除任务「${item.name}」？执行记录一起删除。`, '删除任务', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deleteTask(item.id)
    await refresh()
    ElMessage.success('已删除')
  } catch (cause) {
    error.value = describeError(cause)
  }
}

async function showRuns(item: ScheduledTaskView): Promise<void> {
  try {
    runs.value = await listRuns(item.id)
    runsTitle.value = `「${item.name}」的执行记录`
    runsVisible.value = true
  } catch (cause) {
    error.value = describeError(cause)
  }
}
</script>

<template>
  <div class="schedule">
    <div class="title">定时任务</div>
    <el-alert v-if="error" type="error" :title="error" :closable="false" show-icon />
    <p class="hint">
      只在应用运行时执行；重启后会把停机期间到期的任务补执行一次。调度用六段 cron（秒 分 时 日 月 周），
      一次性任务写成 <code>ONCE:2026-12-06T09:00:00Z</code>。
    </p>

    <el-form :inline="true" class="form">
      <el-form-item label="名称">
        <el-input v-model="name" placeholder="例如：每日待办" style="width: 160px" />
      </el-form-item>
      <el-form-item label="调度">
        <el-input v-model="schedule" style="width: 180px" />
      </el-form-item>
      <el-form-item label="时区">
        <el-input v-model="timezone" style="width: 140px" />
      </el-form-item>
    </el-form>
    <el-input
      v-model="prompt"
      type="textarea"
      :rows="2"
      placeholder="到点发给模型的提示词，例如：总结今天的待办事项"
    />
    <div class="actions">
      <el-button type="primary" :loading="creating" @click="onCreate">新建任务</el-button>
    </div>

    <el-table v-loading="loading" :data="tasks" size="small">
      <el-table-column prop="name" label="名称" min-width="120" />
      <el-table-column prop="schedule" label="调度" min-width="150" />
      <el-table-column label="下次执行" min-width="180">
        <template #default="{ row }">{{ row.nextRunAt ?? '已结束' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="row.enabled ? 'success' : 'info'">
            {{ row.enabled ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="230">
        <template #default="{ row }">
          <el-button size="small" @click="onRun(row)">立即执行</el-button>
          <el-button size="small" text @click="showRuns(row)">记录</el-button>
          <el-button size="small" text type="danger" @click="onDelete(row)">删除</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="还没有定时任务" :image-size="60" />
      </template>
    </el-table>

    <el-dialog v-model="runsVisible" :title="runsTitle" width="720px">
      <el-table :data="runs" size="small">
        <el-table-column prop="startedAt" label="开始" min-width="170" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'done' ? 'success' : 'danger'">
              {{ row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="summary" label="结果" min-width="260" />
      </el-table>
    </el-dialog>
  </div>
</template>

<style scoped>
.schedule {
  display: flex;
  flex-direction: column;
  gap: 12px;
  background: #ffffff;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  padding: 16px;
}

.title {
  font-size: 16px;
  font-weight: 600;
}

.hint {
  margin: 0;
  color: #909399;
  font-size: 12px;
}

.form {
  display: flex;
  flex-wrap: wrap;
}

.actions {
  display: flex;
  justify-content: flex-end;
}
</style>
