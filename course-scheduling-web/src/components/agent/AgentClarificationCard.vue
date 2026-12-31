<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { AgentClarificationMeta, AgentClarificationSelection } from '@/types/agent'

/**
 * 助手结构化候选选择卡（design-detail §2 第 6 项 / spec「结构化候选选择卡」）。
 * 只做澄清：选中候选后 emit submit，由上层拼结构化追问走既有 `agent.sendMessage`；
 * 本组件不调用任何动作确认或业务写接口，也不替代动作卡的确认语义。
 */
const props = defineProps<{
  clarification: AgentClarificationMeta
  expired: boolean
  /** 提交失败提示（上层 sendMessage 失败时回传） */
  error?: string
  /** 发送中：禁用提交，避免重复发送 */
  submitting?: boolean
}>()

const emit = defineEmits<{
  (e: 'submit', payload: AgentClarificationSelection): void
}>()

const multiple = computed(() => props.clarification.selectionMode === 'MULTIPLE')
const candidates = computed(() => props.clarification.candidates ?? [])

/** 单选用 singleId，多选用 multiIds；二者互斥但保持同一份“当前选中”语义 */
const singleId = ref<number | null>(null)
const multiIds = ref<number[]>([])

/** 候选集合签名：上层重建 clarification 对象但候选未变时不重置选中 */
const candidateSignature = computed(() =>
  candidates.value.map((item) => `${item.type}:${item.id}`).join('|'),
)

watch([candidateSignature, () => props.expired], ([nextSignature], [prevSignature]) => {
  if (nextSignature === prevSignature) return
  singleId.value = null
  multiIds.value = []
})

const selectedIds = computed<number[]>(() => {
  if (props.expired) return []
  if (multiple.value) return multiIds.value.slice()
  return singleId.value === null ? [] : [singleId.value]
})

const locked = computed(() => props.expired || props.submitting === true)
const canSubmit = computed(() => !locked.value && selectedIds.value.length > 0)

function candidateKey(candidate: { type: string; id: number }): string {
  return `${candidate.type}-${candidate.id}`
}

function onSingleChange(value: string | number | boolean | undefined): void {
  singleId.value = typeof value === 'number' ? value : null
}

function submit(): void {
  if (!canSubmit.value) return
  const picked = candidates.value.filter((item) => selectedIds.value.includes(item.id))
  if (picked.length === 0) return
  emit('submit', {
    ids: picked.map((item) => item.id),
    labels: picked.map((item) => item.label),
  })
}
</script>

<template>
  <el-card class="agent-clarify-card" shadow="never">
    <template #header>
      <div class="agent-clarify-head">
        <span class="agent-clarify-title">请选择要澄清的候选</span>
        <el-tag type="info" effect="light">{{ multiple ? '可多选' : '单选' }}</el-tag>
      </div>
    </template>

    <div class="agent-clarify-body">
      <div class="agent-clarify-source">
        仅用于澄清，不执行操作；提交后只会继续对话，不会修改任何业务数据。
      </div>

      <el-checkbox-group
        v-if="multiple"
        v-model="multiIds"
        class="agent-clarify-options"
        :disabled="locked"
        aria-label="候选多选"
      >
        <el-checkbox
          v-for="candidate in candidates"
          :key="candidateKey(candidate)"
          class="agent-clarify-option"
          :value="candidate.id"
        >
          <span class="agent-clarify-label">{{ candidate.label }}</span>
          <span v-if="candidate.hint" class="agent-clarify-hint">{{ candidate.hint }}</span>
        </el-checkbox>
      </el-checkbox-group>

      <el-radio-group
        v-else
        class="agent-clarify-options"
        :model-value="singleId"
        :disabled="locked"
        aria-label="候选单选"
        @update:model-value="onSingleChange"
      >
        <el-radio
          v-for="candidate in candidates"
          :key="candidateKey(candidate)"
          class="agent-clarify-option"
          :value="candidate.id"
        >
          <span class="agent-clarify-label">{{ candidate.label }}</span>
          <span v-if="candidate.hint" class="agent-clarify-hint">{{ candidate.hint }}</span>
        </el-radio>
      </el-radio-group>

      <el-alert
        v-if="expired"
        class="agent-clarify-alert"
        type="warning"
        :closable="false"
        show-icon
        title="候选已过期，无法再提交"
      >
        <template #default>
          请在下方输入框重新描述要查询或办理的内容，助手会重新列出候选。
        </template>
      </el-alert>

      <el-alert
        v-if="error"
        class="agent-clarify-alert agent-clarify-error"
        type="error"
        :closable="false"
        show-icon
        :title="error"
      />

      <div class="agent-clarify-footer">
        <el-button
          class="agent-clarify-submit"
          type="primary"
          :disabled="!canSubmit"
          :loading="submitting === true && !expired"
          @click="submit"
        >
          {{ error ? '重试提交选择' : '提交选择' }}
        </el-button>
        <span v-if="!expired && selectedIds.length === 0" class="agent-clarify-tip">
          请先选择至少一项
        </span>
        <span v-else-if="!expired" class="agent-clarify-tip">已选 {{ selectedIds.length }} 项</span>
      </div>
    </div>
  </el-card>
</template>

<style scoped>
.agent-clarify-card {
  margin-top: 6px;
  font-size: 12.5px;
  line-height: 1.7;
}
.agent-clarify-card :deep(.el-card__header) {
  padding: 8px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.agent-clarify-card :deep(.el-card__body) {
  padding: 10px 12px;
}
.agent-clarify-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.agent-clarify-title {
  font-weight: 600;
  font-size: 13px;
  color: var(--el-text-color-primary);
}
.agent-clarify-source {
  color: var(--el-text-color-secondary);
  font-size: 11.5px;
}
.agent-clarify-options {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 4px;
  margin-top: 8px;
  width: 100%;
}
.agent-clarify-option {
  display: flex;
  align-items: flex-start;
  height: auto;
  margin-right: 0;
  padding: 4px 6px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  white-space: normal;
}
.agent-clarify-label {
  color: var(--el-text-color-primary);
}
.agent-clarify-hint {
  margin-left: 6px;
  color: var(--el-text-color-secondary);
  font-size: 11.5px;
}
.agent-clarify-alert {
  margin-top: 8px;
}
.agent-clarify-footer {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
}
.agent-clarify-tip {
  color: var(--el-text-color-secondary);
  font-size: 11.5px;
}
</style>
