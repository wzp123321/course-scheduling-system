<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import type {
  ActionRequestPhase,
  AgentActionVO,
  AgentGuideLinkVO,
  AgentMessageVO,
} from '@/types/agent'
import AgentActionCard from './AgentActionCard.vue'
import AgentGuideCard from './AgentGuideCard.vue'

/**
 * 消息时间线 + 操作卡区（design-detail §10.5.3）。
 * 所有消息正文仅做纯文本插值；模型文字里的“确认/已办理”不会生成按钮或 API 调用。
 */
const props = defineProps<{
  messages: AgentMessageVO[]
  actionMap: Record<number, AgentActionVO>
  confirmPhaseByAction: Record<number, ActionRequestPhase>
  cancelPhaseByAction: Record<number, ActionRequestPhase>
  hasOlder: boolean
  loadingOlder: boolean
  streamingText?: string
  actionLoadFailures?: Record<number, string>
}>()
const emit = defineEmits<{
  (e: 'load-older'): void
  (e: 'action-confirm', actionId: number): void
  (e: 'action-cancel', actionId: number): void
  (e: 'action-retry', actionId: number): void
  (e: 'action-refresh', actionId: number): void
  (e: 'guide-open', link: AgentGuideLinkVO): void
  (e: 'reload-page'): void
}>()

const scroller = ref<HTMLElement | null>(null)
const nearBottom = ref(true)

const orderedActions = computed(() =>
  Object.values(props.actionMap).sort((a, b) => a.id - b.id),
)
const failedActionIds = computed(() =>
  Object.keys(props.actionLoadFailures ?? {})
    .map((key) => Number(key))
    .filter((id) => !props.actionMap[id]),
)

function onScroll(): void {
  const el = scroller.value
  if (!el) return
  nearBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < 80
}

watch(
  () => [props.messages.length, props.streamingText ?? ''] as const,
  async () => {
    if (!nearBottom.value) return
    await nextTick()
    const el = scroller.value
    if (el) el.scrollTop = el.scrollHeight
  },
)

function safeNotice(message: AgentMessageVO): string {
  const meta = message.meta
  if (!meta || typeof meta !== 'object') return ''
  const notice = (meta as Record<string, unknown>).privacyNotice
  return typeof notice === 'string' ? notice : ''
}

function sensitive(message: AgentMessageVO): boolean {
  const meta = message.meta
  return !!meta && typeof meta === 'object' && (meta as Record<string, unknown>).sentSensitiveData === true
}
</script>

<template>
  <div ref="scroller" class="agent-message-list" @scroll="onScroll">
    <div v-if="hasOlder" class="agent-load-older">
      <el-button size="small" text :loading="loadingOlder" @click="emit('load-older')">加载更早消息</el-button>
    </div>

    <template v-if="messages.length > 0">
      <div
        v-for="message in messages"
        :key="message.id"
        class="agent-message"
        :class="[`role-${String(message.role).toLowerCase()}`, message.role === 'USER' ? 'on-right' : 'on-left']"
      >
        <div v-if="message.role === 'ACTION_RESULT'" class="agent-message-result">
          <span class="agent-message-result-tag">办理结果</span>
          <span class="agent-message-content">{{ message.content }}</span>
        </div>
        <div v-else class="agent-bubble">
          <div class="agent-message-content">{{ message.content }}</div>
          <div v-if="sensitive(message)" class="agent-message-privacy">
            相关文本会交给模型处理
            <div v-if="safeNotice(message)" class="agent-message-privacy-notice">{{ safeNotice(message) }}</div>
          </div>
        </div>
      </div>
    </template>
    <div v-if="streamingText" class="agent-message on-left">
      <div class="agent-bubble agent-streaming-bubble">
        <div class="agent-message-content">{{ streamingText }}<span class="agent-streaming-caret" /></div>
        <div class="agent-streaming-label">生成中</div>
      </div>
    </div>
    <div v-else-if="messages.length === 0 && orderedActions.length === 0" class="agent-empty-hint">
      描述要查询或办理的事，例如“查一下今天有哪些课”或“把这个学生调到周五的时段”。
      助手只读取当前教师的数据；写入需要你在预览卡上确认。
    </div>

    <div v-if="orderedActions.length > 0" class="agent-actions">
      <template v-for="action in orderedActions" :key="action.id">
        <AgentGuideCard
          v-if="action.mode === 'GUIDED'"
          :action="action"
          @open-guide="emit('guide-open', $event)"
        />
        <AgentActionCard
          v-else
          :action="action"
          :confirm-phase="confirmPhaseByAction[action.id] ?? 'idle'"
          :cancel-phase="cancelPhaseByAction[action.id] ?? 'idle'"
          @confirm="emit('action-confirm', $event)"
          @cancel="emit('action-cancel', $event)"
          @retry-confirm="emit('action-retry', $event)"
          @retry-cancel="emit('action-cancel', $event)"
          @refresh-action="emit('action-refresh', $event)"
          @reload-page="emit('reload-page')"
        />
      </template>
    </div>

    <div v-for="id in failedActionIds" :key="`failed-${id}`" class="agent-action-load-failure">
      <span>{{ actionLoadFailures?.[id] || '动作详情加载失败' }}</span>
      <el-button size="small" text type="primary" @click="emit('action-refresh', id)">重试加载动作</el-button>
    </div>
  </div>
</template>

<style scoped>
.agent-message-list {
  flex: 1;
  overflow-y: auto;
  padding: 12px;
  min-height: 0;
}
.agent-load-older {
  text-align: center;
  margin-bottom: 6px;
}
.agent-message {
  display: flex;
  margin-bottom: 10px;
}
.agent-message.on-right {
  justify-content: flex-end;
}
.agent-message.on-left {
  justify-content: flex-start;
}
.agent-bubble {
  max-width: 88%;
  padding: 7px 10px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-primary);
  font-size: 13px;
  line-height: 1.65;
}
.role-user .agent-bubble {
  background: var(--el-color-primary);
  color: #fff;
}
.agent-message-content {
  white-space: pre-wrap;
  word-break: break-word;
}
.agent-streaming-bubble {
  border: 1px solid var(--el-border-color-lighter);
}
.agent-streaming-caret {
  display: inline-block;
  width: 2px;
  height: 1em;
  margin-left: 2px;
  vertical-align: -2px;
  background: var(--el-color-primary);
  animation: agent-caret-blink 1s steps(1) infinite;
}
@keyframes agent-caret-blink {
  50% { opacity: 0; }
}
.agent-streaming-label {
  margin-top: 4px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.agent-message-privacy {
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--css-color-warning);
}
.agent-message-privacy-notice {
  white-space: pre-wrap;
  color: var(--el-text-color-regular);
}
.agent-message-result {
  display: flex;
  gap: 6px;
  width: 100%;
  padding: 6px 8px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
  border-left: 3px solid var(--el-border-color);
  color: var(--el-text-color-regular);
  font-size: 12px;
  line-height: 1.6;
}
.agent-message-result-tag {
  flex: none;
  color: var(--el-text-color-secondary);
  font-weight: 600;
}
.agent-empty-hint {
  padding: 24px 8px;
  text-align: center;
  color: var(--el-text-color-secondary);
  font-size: 12.5px;
  line-height: 1.8;
}
.agent-actions {
  margin-top: 12px;
}
.agent-action-load-failure {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 8px;
  border: 1px dashed var(--el-border-color);
  border-radius: 6px;
  margin-bottom: 8px;
  color: var(--css-color-warning);
  font-size: 12px;
}
</style>
