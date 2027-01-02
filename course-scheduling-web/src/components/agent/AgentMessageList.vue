<script setup lang="ts">
import { computed } from 'vue'
import { Bubble, BubbleList } from 'vue-element-plus-x'
import type {
  ActionRequestPhase,
  AgentActionVO,
  AgentClarificationCandidate,
  AgentClarificationMeta,
  AgentClarificationSelection,
  AgentClarificationSubmitPayload,
  AgentGuideLinkVO,
  AgentMessageVO,
} from '@/types/agent'
import { agentTimeMs } from '@/utils/agent'
import AgentActionCard from './AgentActionCard.vue'
import AgentClarificationCard from './AgentClarificationCard.vue'
import AgentGuideCard from './AgentGuideCard.vue'
import AgentRichContent from './AgentRichContent.vue'

/** 与后端 AgentClarificationLoader 的默认生命周期保持一致：TTL 600s、最多跨 1 轮 */
const CLARIFICATION_TTL_MS = 600 * 1000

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
  /** 澄清卡提交失败文案（messageId → 文案），由上层 sendMessage 结果回传 */
  clarificationErrors?: Record<number, string>
  /** 澄清卡发送中：禁用提交避免重复发送 */
  clarificationBusy?: boolean
}>()
const emit = defineEmits<{
  (e: 'load-older'): void
  (e: 'action-confirm', actionId: number): void
  (e: 'action-cancel', actionId: number): void
  (e: 'action-retry', actionId: number): void
  (e: 'action-refresh', actionId: number): void
  (e: 'guide-open', link: AgentGuideLinkVO): void
  (e: 'reload-page'): void
  (e: 'clarification-submit', payload: AgentClarificationSubmitPayload): void
}>()

type AgentBubbleItem = {
  id: string | number
  itemType: 'user' | 'assistant' | 'result' | 'streaming'
  placement: 'start' | 'end'
  content: string
  privacy?: boolean
  privacyNotice?: string
  clarification?: AgentClarificationMeta
  clarificationExpired?: boolean
}

const orderedActions = computed(() =>
  Object.values(props.actionMap).sort((a, b) => a.id - b.id),
)
const failedActionIds = computed(() =>
  Object.keys(props.actionLoadFailures ?? {})
    .map((key) => Number(key))
    .filter((id) => !props.actionMap[id]),
)

const safeNotice = (message: AgentMessageVO): string => {
  const meta = message.meta
  if (!meta || typeof meta !== 'object') return ''
  const notice = (meta as Record<string, unknown>).privacyNotice
  return typeof notice === 'string' ? notice : ''
};

const sensitive = (message: AgentMessageVO): boolean => {
  const meta = message.meta
  return !!meta && typeof meta === 'object' && (meta as Record<string, unknown>).sentSensitiveData === true
};

const nonEmptyString = (value: unknown): string | undefined => {
  return typeof value === 'string' && value.trim() !== '' ? value : undefined
};

const parseCandidate = (raw: unknown): AgentClarificationCandidate | null => {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null
  const c = raw as Record<string, unknown>
  const id = c.id
  if (typeof id !== 'number' || !Number.isInteger(id) || id <= 0) return null
  const type = nonEmptyString(c.type) ?? ''
  const label = nonEmptyString(c.label) ?? `${type}#${id}`
  const hint = nonEmptyString(c.hint)
  return hint === undefined ? { type, id, label } : { type, id, label, hint }
};

/**
 * 解析 `message.meta.clarification`：仅 ASSISTANT 消息、`candidates` 必须是数组且至少 1 个合法候选；
 * `selectionMode` 缺省 / null / 未知值一律按 `SINGLE`（旧 meta_json 向后兼容）。
 */
const parseClarification = (message: AgentMessageVO): AgentClarificationMeta | null => {
  if (message.role !== 'ASSISTANT') return null
  const meta = message.meta
  if (!meta || typeof meta !== 'object' || Array.isArray(meta)) return null
  const raw = (meta as Record<string, unknown>).clarification
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null
  const r = raw as Record<string, unknown>
  if (!Array.isArray(r.candidates)) return null
  const candidates = r.candidates
    .map((item) => parseCandidate(item))
    .filter((item): item is AgentClarificationCandidate => item !== null)
  if (candidates.length === 0) return null
  const turnIndex =
    typeof r.turnIndex === 'number' && Number.isInteger(r.turnIndex) && r.turnIndex > 0 ? r.turnIndex : undefined
  const out: AgentClarificationMeta = {
    sourceTool: nonEmptyString(r.sourceTool) ?? '',
    selectionMode: r.selectionMode === 'MULTIPLE' ? 'MULTIPLE' : 'SINGLE',
    candidates,
  }
  const fingerprint = nonEmptyString(r.queryFingerprint)
  if (fingerprint !== undefined) out.queryFingerprint = fingerprint
  const createdAt = nonEmptyString(r.createdAt)
  if (createdAt !== undefined) out.createdAt = createdAt
  if (turnIndex !== undefined) out.turnIndex = turnIndex
  const topicGroup = nonEmptyString(r.topicGroup)
  if (topicGroup !== undefined) out.topicGroup = topicGroup
  return out
};

/**
 * 过期判定（只读、无副作用，绝不触发任何写操作）：
 * 1) createdAt（缺省回落消息自身 createdAt）无法解析、早于当前时间超过 TTL、或晚于当前时间 → 过期；
 * 2) 该澄清之后已出现新的用户消息（≥1 条）说明对话已推进，候选不再有效。
 */
const isClarificationExpired = (
  clarification: AgentClarificationMeta,
  message: AgentMessageVO,
  laterUserMessages: number,
  nowMs: number,
): boolean => {
  const createdMs = agentTimeMs(clarification.createdAt ?? message.createdAt ?? null)
  if (Number.isNaN(createdMs)) return true
  const age = nowMs - createdMs
  if (age < 0 || age > CLARIFICATION_TTL_MS) return true
  return laterUserMessages >= 1
};

const laterUserCount = (messages: AgentMessageVO[], index: number): number => {
  let count = 0
  for (let i = index + 1; i < messages.length; i++) {
    if (messages[i].role === 'USER') count++
  }
  return count
};

const clarificationSubmit = (messageId: number, selection: AgentClarificationSelection): void => {
  emit('clarification-submit', {
    messageId,
    ids: selection.ids,
    labels: selection.labels,
  })
};

const clarificationErrorOf = (id: string | number): string | undefined => {
  return typeof id === 'number' ? props.clarificationErrors?.[id] : undefined
};

const onClarificationCardSubmit = (item: AgentBubbleItem, selection: AgentClarificationSelection): void => {
  if (typeof item.id !== 'number') return
  clarificationSubmit(item.id, selection)
};

const items = computed<AgentBubbleItem[]>(() => {
  const out: AgentBubbleItem[] = props.messages.map((message, index) => {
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
    const clarification = parseClarification(message)
    if (clarification) {
      item.clarification = clarification
      item.clarificationExpired = isClarificationExpired(
        clarification,
        message,
        laterUserCount(props.messages, index),
        Date.now(),
      )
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

const loadOlder = (): void => {
  if (!props.hasOlder || props.loadingOlder) return
  emit('load-older')
};
</script>

<template>
  <div class="agent-message-list">
    <!-- 非虚拟模式（:virtual="false"）下 BubbleList 不触发 loadMoreTop，加载更早消息用显式按钮 -->
    <div v-if="hasOlder" class="agent-load-older">
      <el-button link :loading="loadingOlder" @click="loadOlder">加载更早消息</el-button>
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
        <div v-else class="agent-bubble-item" :class="`is-${item.placement}`">
          <div class="agent-bubble-row" :class="`is-${item.placement}`">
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
          <!-- 结构化澄清候选卡：挂在所属助手消息气泡下方，提交只走结构化追问 -->
          <AgentClarificationCard
            v-if="item.clarification"
            class="agent-bubble-clarification"
            :clarification="item.clarification"
            :expired="item.clarificationExpired === true"
            :error="clarificationErrorOf(item.id)"
            :submitting="clarificationBusy === true"
            @submit="onClarificationCardSubmit(item, $event)"
          />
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
      <el-button link type="primary" @click="emit('action-refresh', id)">重试加载动作</el-button>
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
.agent-bubble-item {
  width: 100%;
}
.agent-bubble-clarification {
  display: block;
}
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
  font-size: var(--el-font-size-extra-small);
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
