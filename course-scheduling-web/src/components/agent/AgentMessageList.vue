<script setup lang="ts">
import { computed } from 'vue'
import { Bubble, BubbleList } from 'vue-element-plus-x'
import type {
  ActionRequestPhase,
  AgentActionVO,
  AgentGuideLinkVO,
  AgentMessageVO,
} from '@/types/agent'
import AgentActionCard from './AgentActionCard.vue'
import AgentGuideCard from './AgentGuideCard.vue'
import AgentRichContent from './AgentRichContent.vue'

/**
 * 消息时间线 + 操作卡区（design-detail §10.5.3）。
 * 助手正文由 AgentRichContent 解析为组件；用户输入与办理结果仍为纯文本。
 * 模型文字里的“确认/已办理”不会生成按钮或 API 调用。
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

type AgentBubbleItem = {
  id: string | number
  itemType: 'user' | 'assistant' | 'result' | 'streaming'
  placement: 'start' | 'end'
  content: string
  privacy?: boolean
  privacyNotice?: string
}

const orderedActions = computed(() =>
  Object.values(props.actionMap).sort((a, b) => a.id - b.id),
)
const failedActionIds = computed(() =>
  Object.keys(props.actionLoadFailures ?? {})
    .map((key) => Number(key))
    .filter((id) => !props.actionMap[id]),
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

const items = computed<AgentBubbleItem[]>(() => {
  const out: AgentBubbleItem[] = props.messages.map((message) => {
    if (message.role === 'USER') {
      return { id: message.id, itemType: 'user', placement: 'end', content: message.content }
    }
    if (message.role === 'ACTION_RESULT') {
      return { id: message.id, itemType: 'result', placement: 'start', content: message.content }
    }
    const item: AgentBubbleItem = {
      id: message.id,
      itemType: 'assistant',
      placement: 'start',
      content: message.content,
    }
    if (sensitive(message)) {
      item.privacy = true
      item.privacyNotice = safeNotice(message)
    }
    return item
  })
  if (props.streamingText) {
    out.push({
      id: 'streaming',
      itemType: 'streaming',
      placement: 'start',
      content: props.streamingText,
    })
  }
  return out
})

function loadOlder(): void {
  if (!props.hasOlder || props.loadingOlder) return
  emit('load-older')
}
</script>

<template>
  <div class="agent-message-list">
    <!-- 非虚拟模式（:virtual="false"）下 BubbleList 不触发 loadMoreTop，加载更早消息用显式按钮 -->
    <div v-if="hasOlder" class="agent-load-older">
      <el-button size="small" text :loading="loadingOlder" @click="loadOlder">加载更早消息</el-button>
    </div>

    <BubbleList
      v-if="items.length > 0"
      class="agent-bubble-list"
      :list="items"
      item-key="id"
      :virtual="false"
      :auto-scroll="true"
      max-height="100%"
    >
      <template #item="{ item }">
        <div v-if="item.itemType === 'result'" class="agent-message-result">
          <span class="agent-message-result-tag">办理结果</span>
          <span class="agent-message-content">{{ item.content }}</span>
        </div>
        <div v-else class="agent-bubble-row" :class="`is-${item.placement}`">
          <Bubble :placement="item.placement" :content="item.content" max-width="100%">
            <template v-if="item.itemType === 'assistant' || item.itemType === 'streaming'" #content>
              <AgentRichContent
                :content="item.content"
                :streaming="item.itemType === 'streaming'"
                :caret="item.itemType === 'streaming'"
              />
            </template>
            <template v-if="item.itemType === 'streaming' || item.privacy" #footer>
              <div v-if="item.itemType === 'streaming'" class="agent-streaming-label">生成中</div>
              <div v-if="item.privacy" class="agent-message-privacy">
                相关文本会交给模型处理
                <div v-if="item.privacyNotice" class="agent-message-privacy-notice">{{ item.privacyNotice }}</div>
              </div>
            </template>
          </Bubble>
        </div>
      </template>
    </BubbleList>

    <div v-if="items.length === 0 && orderedActions.length === 0" class="agent-empty-hint">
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
  flex: 1 1 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 12px;
}
.agent-message-list .agent-bubble-list {
  flex: 1 1 0;
  min-height: 0;
  height: auto;
}
.agent-load-older {
  flex: none;
  display: flex;
  justify-content: center;
  padding-bottom: 8px;
}
/* BubbleList 自定义项容器默认居中，按 placement 重新左右对齐 */
.agent-bubble-row {
  display: flex;
  width: 100%;
}
.agent-bubble-row.is-end {
  justify-content: flex-end;
}
.agent-bubble-row.is-start {
  justify-content: flex-start;
}
/* 助手气泡占满可用宽度，确保内部 el-table 有确定宽度，避免列挤压或内容溢出 */
.agent-bubble-row.is-start :deep(.elx-bubble__content-wrapper),
.agent-bubble-row.is-start :deep(.elx-bubble__content) {
  width: 100%;
  max-width: 100%;
}
.agent-message-content {
  white-space: pre-wrap;
  word-break: break-word;
}
.agent-streaming-label {
  margin-top: 4px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.agent-message-privacy {
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--el-color-warning);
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
  color: var(--el-color-warning);
  font-size: 12px;
}
</style>
