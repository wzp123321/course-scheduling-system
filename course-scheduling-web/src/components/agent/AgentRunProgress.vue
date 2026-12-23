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
  <div v-if="run" class="agent-run-progress" :data-run-status="run.status">
    <div class="agent-run-head">
      <span class="agent-run-status">{{ runStatusLabel(run.status) }}</span>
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

    <ul v-if="toolProgress.length > 0 && run.status === 'RUNNING'" class="agent-tool-list">
      <li v-for="tool in toolProgress" :key="tool.toolCallId" class="agent-tool-item">
        <span class="agent-tool-name">{{ tool.toolName }}</span>
        <span v-if="tool.status === 'RUNNING'" class="agent-tool-state">处理中…</span>
        <span v-else-if="tool.status === 'SUCCEEDED'" class="agent-tool-state ok">
          完成{{ tool.durationMs !== undefined ? ` · ${tool.durationMs}ms` : '' }}
        </span>
        <span v-else class="agent-tool-state fail">失败</span>
      </li>
    </ul>

    <p v-if="run.status === 'FAILED'" class="agent-run-error">{{ errorText }}</p>
    <p v-if="run.status === 'WAITING_CONFIRMATION'" class="agent-run-waiting">
      操作预览已生成，请在上方动作卡中确认或取消。
    </p>
  </div>
</template>

<style scoped>
.agent-run-progress {
  margin: 8px 12px;
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  font-size: 12px;
}
.agent-run-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.agent-run-status {
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.agent-run-stopping {
  color: var(--css-color-warning);
}
.agent-tool-list {
  list-style: none;
  margin: 6px 0 0;
  padding: 0;
}
.agent-tool-item {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  line-height: 1.8;
  color: var(--el-text-color-regular);
}
.agent-tool-state.ok {
  color: var(--css-color-success);
}
.agent-tool-state.fail {
  color: var(--css-color-danger);
}
.agent-run-error {
  margin: 6px 0 0;
  color: var(--css-color-danger);
}
.agent-run-waiting {
  margin: 6px 0 0;
  color: var(--el-text-color-regular);
}
</style>
