<script setup lang="ts">
import { computed } from 'vue'
import type { AgentPageContext, AgentPageContextKey } from '@/types/agent'

/**
 * 当前发送将携带的页面上下文（design-detail §10.6.1）。
 * 仅展示白名单字段；用户可移除单项或清空，关闭助手不会清空。
 */
const props = defineProps<{ context: AgentPageContext | null; disabled?: boolean }>()
const emit = defineEmits<{
  (e: 'dismiss', key: AgentPageContextKey): void
  (e: 'clear'): void
}>()

const LABELS: Record<AgentPageContextKey, string> = {
  routeName: '页面',
  month: '月份',
  date: '日期',
  subjectId: '学科',
  studentId: '学生',
  lessonId: '课次',
  billId: '收费单',
  refundId: '退费单',
  refundPendingId: '未挂账退款',
}

const items = computed(() => {
  const ctx = props.context
  if (!ctx) return []
  const out: { key: AgentPageContextKey; label: string; value: string }[] = []
  for (const key of Object.keys(LABELS) as AgentPageContextKey[]) {
    const value = ctx[key]
    if (value === undefined) continue
    out.push({ key, label: LABELS[key], value: String(value) })
  }
  return out
})
</script>

<template>
  <div v-if="items.length > 0" class="agent-context-bar">
    <span class="agent-context-title">当前上下文</span>
    <span v-for="item in items" :key="item.key" class="agent-context-chip">
      {{ item.label }}：{{ item.value }}
      <button
        type="button"
        class="agent-context-remove"
        :disabled="disabled"
        :aria-label="`移除${item.label}上下文`"
        @click="emit('dismiss', item.key)"
      >
        ×
      </button>
    </span>
    <button type="button" class="agent-context-clear" :disabled="disabled" @click="emit('clear')">清空</button>
  </div>
</template>

<style scoped>
.agent-context-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  padding: 8px 12px;
  border-top: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-light);
  font-size: 12px;
}
.agent-context-title {
  color: var(--el-text-color-secondary);
}
.agent-context-chip {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 1px 6px;
  border-radius: var(--el-border-radius-base);
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary-dark-2);
}
.agent-context-remove {
  border: 0;
  background: transparent;
  color: inherit;
  cursor: pointer;
  padding: 0 2px;
  line-height: 1;
}
.agent-context-clear {
  border: 0;
  background: transparent;
  color: var(--el-color-primary);
  cursor: pointer;
  padding: 0 2px;
}
.agent-context-remove:disabled,
.agent-context-clear:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
</style>
