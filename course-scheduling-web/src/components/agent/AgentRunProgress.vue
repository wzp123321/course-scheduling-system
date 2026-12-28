<script setup lang="ts">
import { computed } from 'vue'
import type { AgentRunVO, AgentToolProgress } from '@/types/agent'
import { agentErrorCopy, runStatusLabel } from '@/utils/agent'

/**
 * 当前 run 的生成进度（design-detail §10.5.2）。
 * 只展示服务端事件里的工具步骤与终态摘要；不把工具调用成功当业务成功。
 */
const props = defineProps<{
  run: AgentRunVO | null
  toolProgress: AgentToolProgress[]
  cancelPending: boolean
}>()
const emit = defineEmits<{ (e: 'cancel-run', runId: number): void }>()

const canCancel = computed(() => !!props.run && props.run.status === 'RUNNING' && !props.run.cancelRequested)
const stopping = computed(
  () => !!props.run && props.run.status === 'RUNNING' && (props.run.cancelRequested || props.cancelPending),
)
const errorText = computed(() => {
  const run = props.run
  if (!run || run.status !== 'FAILED') return ''
  return agentErrorCopy(run.errorCode, run.errorMessage)
})
</script>

<template>
  <el-card
    v-if="run"
    class="agent-run-progress"
    shadow="never"
    :data-run-status="run.status"
  >
    <template #header>
      <div class="agent-run-head">
        <el-tag size="small" effect="plain">{{ runStatusLabel(run.status) }}</el-tag>
        <span v-if="stopping" class="agent-run-stopping">正在停止…</span>
        <el-button
          v-if="canCancel"
          class="agent-cancel-run-btn"
          size="small"
          text
          type="danger"
          :loading="cancelPending"
          @click="emit('cancel-run', run.id)"
        >
          停止运行
        </el-button>
      </div>
    </template>

    <el-table
      v-if="toolProgress.length > 0 && run.status === 'RUNNING'"
      :data="toolProgress"
      border
      size="small"
      class="agent-tool-table"
    >
      <el-table-column prop="toolName" label="工具" min-width="120" />
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag size="small" effect="plain" :type="row.status === 'SUCCEEDED' ? 'success' : row.status === 'FAILED' ? 'danger' : 'info'">
            <template v-if="row.status === 'RUNNING'">处理中…</template>
            <template v-else-if="row.status === 'SUCCEEDED'">
              完成{{ row.durationMs !== undefined ? ` · ${row.durationMs}ms` : '' }}
            </template>
            <template v-else>失败</template>
          </el-tag>
        </template>
      </el-table-column>
    </el-table>

    <el-alert v-if="run.status === 'FAILED'" class="agent-run-error" type="error" :closable="false" :title="errorText" />
    <el-alert
      v-if="run.status === 'WAITING_CONFIRMATION'"
      class="agent-run-waiting"
      type="info"
      :closable="false"
      title="操作预览已生成，请在上方动作卡中确认或取消。"
    />
  </el-card>
</template>

<style scoped>
.agent-run-progress {
  margin: 8px 12px;
  font-size: 12px;
}
.agent-run-progress :deep(.el-card__header) {
  padding: 6px 10px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.agent-run-progress :deep(.el-card__body) {
  padding: 8px 10px;
}
.agent-run-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.agent-run-stopping {
  color: var(--el-color-warning);
}
.agent-tool-table {
  width: 100%;
}
.agent-run-error,
.agent-run-waiting {
  margin-top: 6px;
}
</style>
