<script setup lang="ts">
import { computed } from 'vue'
import { useAgentStore } from '@/stores/agent'
import type { AgentArea } from '@/types/agent'

/**
 * 共用顶栏入口（design-detail §10.5.2）。
 * 两个布局各挂一份；按钮始终可点开信息抽屉，可用性由 store 的状态决定。
 */
const props = defineProps<{ area: AgentArea }>()
const agent = useAgentStore()

const status = computed(() => agent.statusByArea[props.area] ?? null)
const phase = computed(() => agent.statusPhaseByArea[props.area] ?? 'idle')

const caption = computed(() => {
  const s = status.value
  if (!s) {
    if (phase.value === 'error') return '助手状态加载失败，点击重试'
    return '正在检查助手状态'
  }
  if (!s.enabled) return '助手未启用'
  if (!s.modelConfigured) return '模型服务尚未配置'
  return s.areaLabel ? `${s.areaLabel}助手` : '教师助手'
})
</script>

<template>
  <el-button class="agent-entry" text bg :data-agent-area="area" @click="agent.openDrawer()">
    <span class="agent-entry-main">教师助手</span>
    <span class="agent-entry-sub">{{ caption }}</span>
  </el-button>
</template>

<style scoped>
.agent-entry {
  height: 36px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 0 10px;
  margin-right: 4px;
}
.agent-entry-main {
  font-weight: 600;
  font-size: 13px;
}
.agent-entry-sub {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  max-width: 190px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
