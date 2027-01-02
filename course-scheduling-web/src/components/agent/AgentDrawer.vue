<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Clock, Close, Plus, Rank, RefreshRight } from '@element-plus/icons-vue'
import { XSender } from 'vue-element-plus-x'
import { useAgentStore } from '@/stores/agent'
import { useAgentContextStore } from '@/stores/agentContext'
import type {
  AgentArea,
  AgentClarificationSubmitPayload,
  AgentGuideLinkVO,
  AgentPageContextKey,
} from '@/types/agent'
import { validatedGuideLink } from '@/utils/agent'
import AgentContextBar from './AgentContextBar.vue'
import AgentMessageList from './AgentMessageList.vue'
import AgentRunProgress from './AgentRunProgress.vue'

/**
 * 右侧助手抽屉。
 * 关闭抽屉/切换历史只影响本地显示，不会取消服务端动作；确认只能来自动作卡按钮。
 */
const props = defineProps<{ area: AgentArea }>()
const agent = useAgentStore()
const ctxStore = useAgentContextStore()
const router = useRouter()

const senderRef = ref<InstanceType<typeof XSender> | null>(null)
const showHistory = ref(false)
const showInfo = ref(false)

const opened = computed({
  get: () => agent.opened,
  set: (value: boolean) => (value ? agent.openDrawer() : agent.closeDrawer()),
})

const status = computed(() => agent.statusByArea[props.area] ?? null)
const phase = computed(() => agent.statusPhaseByArea[props.area] ?? 'idle')
const usable = computed(() => agent.statusUsable && agent.area === props.area)
const statusBusy = computed(() => phase.value === 'loading')
const tools = computed(() => status.value?.tools ?? [])
const contextSnapshot = computed(() => ctxStore.snapshot(props.area))
const toolProgressList = computed(() => Object.values(agent.toolProgress))
const running = computed(() => agent.activeRun?.status === 'RUNNING')
const canSend = computed(() => usable.value && agent.sendPhase === 'idle' && !running.value)
const statusReady = computed(() => usable.value && phase.value === 'ready')

const disabledReasonText = computed(() => {
  const s = status.value
  if (!s) return ''
  if (!s.enabled) {
    if (s.disabledReason === 'DISABLED_BY_CONFIG') return '教师助手暂未启用'
    if (s.disabledReason === 'MODEL_CONFIG_INCOMPLETE') return '模型配置未完成，教师助手暂未启用'
    if (s.disabledReason === 'ENDPOINT_NOT_ALLOWED') return '模型服务配置不可用，教师助手暂未启用'
    return s.disabledReason ? '教师助手暂不可用' : '教师助手暂未启用'
  }
  if (!s.modelConfigured) return '模型服务尚未配置，教师助手暂不可用'
  return ''
})

const sendHint = computed(() => {
  if (!usable.value) return ''
  if (agent.sendPhase === 'submitting') return '正在发送请求…'
  if (agent.sendPhase === 'uncertain') return '发送结果未知，请用同一请求重试发送，确认结果前不要重复提问'
  if (running.value) return '助手正在处理上一条消息，可等待完成或停止运行'
  return 'Enter 发送，Shift+Enter 换行；执行操作需点击动作卡的“确认执行”'
})

// 空会话的快捷示例只填入输入框，绝不自动发送；不含任何写操作或业务参数
const EMPTY_EXAMPLES: Record<AgentArea, string[]> = {
  admin: ['查看本月课次进度如何？', '有哪些未挂账退款待处理？', '如何修改学生单价？'],
  workbench: ['查看今天的课表', '查看本月还有哪些待办？', '如何记录部分上课？'],
}
const emptyExamples = computed(() => {
  if (!usable.value || running.value || showHistory.value || agent.sendPhase !== 'idle') return []
  if (agent.currentConversationId !== null || agent.messages.length > 0) return []
  return EMPTY_EXAMPLES[props.area]
})

watch(
  () => agent.area,
  () => {
    senderRef.value?.clear()
  },
)

const retryStatus = (): void => {
  void agent.loadStatus(props.area)
};

const submit = async (): Promise<void> => {
  if (!canSend.value) return
  const text = senderRef.value?.getModelValue().text?.trim() ?? ''
  if (!text) return
  const ok = await agent.sendMessage(text)
  if (ok) senderRef.value?.clear()
};

const retrySend = async (): Promise<void> => {
  if (agent.sendPhase !== 'uncertain') return
  const ok = await agent.retryPendingSend()
  if (ok) senderRef.value?.clear()
};

const pickExample = (text: string): void => {
  if (!canSend.value) return
  senderRef.value?.setText(text)
  senderRef.value?.focus('last')
};

const onNewConversation = (): void => {
  showHistory.value = false
  agent.startNewConversation()
  senderRef.value?.clear()
};

const onSelectConversation = async (id: number): Promise<void> => {
  showHistory.value = false
  await agent.selectConversation(id)
};

const onDismissContext = (key: AgentPageContextKey): void => {
  ctxStore.dismissKey(key)
};

const onClearContext = (): void => {
  ctxStore.dismissAll()
};

const onGuideOpen = (link: AgentGuideLinkVO): void => {
  const target = validatedGuideLink(link)
  if (!target) return
  // 先关面板（不取消任何动作），再导航到已校验的站内目标
  agent.closeDrawer()
  void router.push({ path: target.path, query: target.query })
};

const onReloadPage = (): void => {
  if (typeof window !== 'undefined' && window.location && typeof window.location.reload === 'function') {
    window.location.reload()
  }
};

// ---- 结构化澄清候选卡：提交只拼追问文本走既有 sendMessage（POST /api/agent/runs），不触碰动作确认 ----
const clarificationErrors = ref<Record<number, string>>({})

/** 追问文本只含候选 ID 与标签，便于服务端按当前有效候选集合校验；不含任何业务参数或操作指令 */
const buildClarificationMessage = (payload: AgentClarificationSubmitPayload): string => {
  const picks = payload.ids.map((id, index) => {
    const label = payload.labels[index] ?? ''
    return label ? `#${id} ${label}` : `#${id}`
  })
  return `澄清选择：${picks.join('；')}`
};

const setClarificationError = (messageId: number, message: string | null): void => {
  const next = { ...clarificationErrors.value }
  if (message === null) delete next[messageId]
  else next[messageId] = message
  clarificationErrors.value = next
};

const onClarificationSubmit = async (payload: AgentClarificationSubmitPayload): Promise<void> => {
  if (payload.ids.length === 0) return
  if (!canSend.value) {
    setClarificationError(payload.messageId, '当前无法发送：助手未就绪或正在处理上一条消息，请稍后再提交')
    return
  }
  const ok = await agent.sendMessage(buildClarificationMessage(payload))
  if (ok) {
    setClarificationError(payload.messageId, null)
    return
  }
  setClarificationError(
    payload.messageId,
    agent.inputError || agent.notice?.message || '提交失败，请点击重试，或在输入框重新描述要查询的内容',
  )
};

// ---- 标题栏拖拽平移：只改本地偏移 ref，不触碰 stores/agent.ts、SSE 运行与动作卡状态 ----
interface DragStart {
  pointerId: number
  startX: number
  startY: number
  originX: number
  originY: number
}

/** 拖动面板时至少保留在视口内的可见边距（px） */
const DRAG_VISIBLE_MARGIN = 16
const dragOffset = ref({ x: 0, y: 0 })
const dragStart = ref<DragStart | null>(null)
const drawerPanelRef = ref<HTMLElement | null>(null)

/**
 * 将偏移量钳制在视口内：面板矩形至少保留 DRAG_VISIBLE_MARGIN 像素可见。
 * getBoundingClientRect 已包含当前 transform，先减去当前偏移还原基准矩形。
 */
const clampOffset = (dx: number, dy: number): { x: number; y: number } => {
  if (typeof window === 'undefined') return { x: dx, y: dy }
  const el = drawerPanelRef.value
  if (!el || typeof el.getBoundingClientRect !== 'function') return { x: dx, y: dy }
  const rect = el.getBoundingClientRect()
  const { x: currentX, y: currentY } = dragOffset.value
  const baseLeft = rect.left - currentX
  const baseTop = rect.top - currentY
  const width = rect.width
  const height = rect.height
  if (width <= 0 || height <= 0) return { x: dx, y: dy }
  const minLeft = DRAG_VISIBLE_MARGIN - width
  const maxLeft = window.innerWidth - DRAG_VISIBLE_MARGIN
  const minTop = DRAG_VISIBLE_MARGIN - height
  const maxTop = window.innerHeight - DRAG_VISIBLE_MARGIN
  let nextX = dx
  let nextY = dy
  const left = baseLeft + dx
  const top = baseTop + dy
  if (left < minLeft) nextX = dx + (minLeft - left)
  else if (left > maxLeft) nextX = dx + (maxLeft - left)
  if (top < minTop) nextY = dy + (minTop - top)
  else if (top > maxTop) nextY = dy + (maxTop - top)
  return { x: Math.round(nextX), y: Math.round(nextY) }
};

const isHeadActionTarget = (target: EventTarget | null): boolean => {
  return typeof Element !== 'undefined' && target instanceof Element && target.closest('.agent-head-actions') !== null
};

const onDragStart = (event: PointerEvent): void => {
  if (typeof event.button === 'number' && event.button !== 0) return
  // 操作按钮区域不触发拖拽
  if (isHeadActionTarget(event.target)) return
  const origin = dragOffset.value
  dragStart.value = {
    pointerId: event.pointerId,
    startX: event.clientX,
    startY: event.clientY,
    originX: origin.x,
    originY: origin.y,
  }
  const el = event.currentTarget as HTMLElement | null
  if (el && typeof el.setPointerCapture === 'function') {
    try {
      el.setPointerCapture(event.pointerId)
    } catch {
      // 忽略指针已失效等异常，不阻塞拖拽
    }
  }
};

const onDragMove = (event: PointerEvent): void => {
  const start = dragStart.value
  if (!start || start.pointerId !== event.pointerId) return
  const dx = start.originX + (event.clientX - start.startX)
  const dy = start.originY + (event.clientY - start.startY)
  dragOffset.value = clampOffset(dx, dy)
};

const endDrag = (event: PointerEvent): void => {
  const start = dragStart.value
  if (!start || start.pointerId !== event.pointerId) return
  dragStart.value = null
  const el = event.currentTarget as HTMLElement | null
  if (el && typeof el.hasPointerCapture === 'function' && typeof el.releasePointerCapture === 'function') {
    try {
      if (el.hasPointerCapture(event.pointerId)) el.releasePointerCapture(event.pointerId)
    } catch {
      // 忽略释放捕获异常
    }
  }
};

const resetDrawerOffset = (): void => {
  dragStart.value = null
  dragOffset.value = { x: 0, y: 0 }
};

const onWindowResize = (): void => {
  dragOffset.value = clampOffset(dragOffset.value.x, dragOffset.value.y)
};

onMounted(() => {
  if (typeof window !== 'undefined') window.addEventListener('resize', onWindowResize)
})

onBeforeUnmount(() => {
  if (typeof window !== 'undefined') window.removeEventListener('resize', onWindowResize)
})
</script>

<template>
  <el-drawer
    v-model="opened"
    direction="rtl"
    size="600px"
    :with-header="false"
    :modal="false"
    modal-penetrable
    :lock-scroll="false"
    append-to-body
    class="agent-drawer"
    :style="{ '--el-drawer-padding-primary': '0px', maxWidth: 'calc(100vw - 16px)' }"
    role="dialog"
    aria-label="教师助手"
    :data-agent-area="area"
  >
    <div
      ref="drawerPanelRef"
      class="agent-shell"
      :style="{ transform: `translate(${dragOffset.x}px, ${dragOffset.y}px)` }"
    >
      <header
        class="agent-head"
        :class="{ dragging: dragStart !== null }"
        @pointerdown="onDragStart"
        @pointermove="onDragMove"
        @pointerup="endDrag"
        @pointercancel="endDrag"
      >
        <div class="agent-head-brand">
          <span class="agent-head-drag-handle" title="按住拖动面板" aria-hidden="true">
            <el-icon class="agent-head-drag-icon"><Rank /></el-icon>
          </span>
          <span class="agent-head-title">教师助手</span>
          <span
            class="agent-head-dot"
            :class="{ ready: statusReady, error: phase === 'error' }"
            :title="statusReady ? '模型已就绪' : '助手状态检查中或不可用'"
          ></span>
        </div>
        <div class="agent-head-actions">
          <el-button
            class="agent-icon-btn agent-reset-btn"
            link
            title="复位右侧"
            aria-label="复位右侧"
            @click="resetDrawerOffset"
          >
            <el-icon><RefreshRight /></el-icon>
          </el-button>
          <el-button
            class="agent-icon-btn"
            link
            title="历史会话"
            :disabled="!usable"
            @click="showHistory = !showHistory"
          >
            <el-icon><Clock /></el-icon>
          </el-button>
          <el-button
            class="agent-icon-btn"
            link
            title="新会话"
            :disabled="agent.sendPhase === 'submitting'"
            @click="onNewConversation"
          >
            <el-icon><Plus /></el-icon>
          </el-button>
          <el-button class="agent-icon-btn" link title="关闭" @click="agent.closeDrawer()">
            <el-icon><Close /></el-icon>
          </el-button>
        </div>
      </header>

      <div class="agent-body">
        <!-- 状态检查/不可用 -->
        <div v-if="!status" class="agent-state">
          <template v-if="phase === 'error'">
            <p>助手状态加载失败，原业务页面不受影响。</p>
            <el-button class="agent-retry-status-btn" @click="retryStatus">重试状态</el-button>
          </template>
          <p v-else>正在检查助手状态…</p>
        </div>

        <div v-else-if="!usable" class="agent-state">
          <p class="agent-unavailable-title">{{ disabledReasonText || '教师助手暂不可用' }}</p>
          <el-button class="agent-retry-status-btn" :loading="statusBusy" @click="retryStatus">
            重试状态
          </el-button>
        </div>

        <!-- 历史列表 -->
        <div v-else-if="showHistory" class="agent-history">
          <p v-if="agent.conversationList.length === 0" class="agent-history-empty">暂无历史会话</p>
          <button
            v-for="item in agent.conversationList"
            :key="item.id"
            type="button"
            class="agent-history-item"
            :class="{ active: item.id === agent.currentConversationId }"
            @click="onSelectConversation(item.id)"
          >
            <span class="agent-history-title">{{ item.title || '未命名会话' }}</span>
            <span class="agent-history-time">{{ item.updatedAt }}</span>
          </button>
          <el-button
            v-if="agent.conversationList.length < agent.conversationTotal"
            link
            @click="agent.loadConversationList(agent.conversationListPage + 1)"
          >
            加载更多历史
          </el-button>
        </div>

        <!-- 对话 -->
        <template v-else>
          <div v-if="agent.notice" class="agent-notice" :data-kind="agent.notice.kind">
            <span>{{ agent.notice.message }}</span>
            <button type="button" class="agent-notice-close" aria-label="关闭提示" @click="agent.clearNotice()">×</button>
          </div>

          <div v-if="agent.messages.length === 0 && !running" class="agent-welcome">
            <h2 class="agent-welcome-title">有什么可以帮你？</h2>
            <p class="agent-welcome-sub">查询课表、账单与收入，或办理常见业务</p>
          </div>

          <AgentRunProgress
            :run="agent.activeRun"
            :tool-progress="toolProgressList"
            :cancel-pending="agent.cancelRunPending"
            @cancel-run="agent.cancelRun($event)"
          />

          <AgentMessageList
            :messages="agent.messages"
            :action-map="agent.actionMap"
            :confirm-phase-by-action="agent.confirmPhaseByAction"
            :cancel-phase-by-action="agent.cancelPhaseByAction"
            :has-older="agent.messagePage * 30 < agent.messageTotal"
            :loading-older="agent.messageOlderLoading"
            :streaming-text="agent.streamingText"
            :action-load-failures="agent.actionLoadFailures"
            :clarification-errors="clarificationErrors"
            :clarification-busy="agent.sendPhase === 'submitting' || running"
            @load-older="agent.loadOlderMessages()"
            @action-confirm="agent.confirmAction($event)"
            @action-cancel="agent.cancelAction($event)"
            @action-retry="agent.confirmAction($event)"
            @action-refresh="agent.loadAction($event)"
            @guide-open="onGuideOpen"
            @reload-page="onReloadPage"
            @clarification-submit="onClarificationSubmit"
          />

          <div v-if="emptyExamples.length > 0" class="agent-examples">
            <div class="agent-examples-title">点击只填入输入框，不会自动发送</div>
            <div class="agent-examples-list">
              <button
                v-for="text in emptyExamples"
                :key="text"
                type="button"
                class="agent-example-btn"
                :disabled="!canSend"
                @click="pickExample(text)"
              >
                {{ text }}
              </button>
            </div>
          </div>
        </template>
      </div>

      <footer v-if="status && usable && !showHistory" class="agent-footer">
        <AgentContextBar
          :context="contextSnapshot"
          :disabled="agent.sendPhase === 'submitting'"
          @dismiss="onDismissContext"
          @clear="onClearContext"
        />
        <div v-if="agent.inputError" class="agent-input-error">{{ agent.inputError }}</div>
        <div v-if="agent.pendingSend" class="agent-pending-send">
          <span class="agent-pending-text">
            待发送：{{ agent.pendingSend.request.message.length > 40 ? agent.pendingSend.request.message.slice(0, 40) + '…' : agent.pendingSend.request.message }}
          </span>
          <el-button
            v-if="agent.sendPhase === 'uncertain'"
            class="agent-retry-send-btn"
            type="primary"
            @click="retrySend"
          >
            重试发送（同一请求）
          </el-button>
        </div>

        <XSender
          ref="senderRef"
          class="agent-sender"
          placeholder="描述要查询或办理的事…"
          :max-length="agent.maxMessageChars"
          submit-type="enter"
          :disabled="!canSend"
          :title="sendHint"
          @submit="submit"
        />

        <div class="agent-footer-meta">
          <span class="agent-char-count">{{ senderRef?.senderState?.textLength ?? 0 }}/{{ agent.maxMessageChars }}</span>
          <button type="button" class="agent-info-toggle" @click="showInfo = !showInfo">
            {{ showInfo ? '收起说明' : '使用说明' }}
          </button>
        </div>

        <div v-if="showInfo" class="agent-info">
          <p>{{ sendHint }}</p>
          <p class="agent-privacy-hint">
            助手只读取当前教师的数据，并把回答所需的最小内容交给模型处理；电话号码、地址等默认打码。
            对话正文默认保留 {{ status.limits.retentionDays }} 天；请勿发送与办理无关的敏感信息。
          </p>
          <details v-if="tools.length > 0" class="agent-tools-details">
            <summary>本区域助手可用的工具（{{ tools.length }}）</summary>
            <ul>
              <li v-for="tool in tools" :key="tool.name">
                <span class="agent-tool-title">{{ tool.title }}</span>
                <span v-if="tool.description">：{{ tool.description }}</span>
              </li>
            </ul>
          </details>
        </div>
      </footer>
    </div>
  </el-drawer>
</template>

<style>
/*
 * Element Plus 默认 `.el-drawer__body { overflow: auto }` 会以抽屉内容区为裁切边界：
 * `.agent-shell` 的 translate 平移向左/上拖时被裁切、向右/下拖时出现滚动条。
 * 仅对助手抽屉放开溢出，使面板可被拖到视口内任意位置（面板范围仍由 clampOffset 限制在视口内）；
 * 消息滚动由内部 `.agent-body`（overflow-y: auto）独立承担，输入区固定在底部不受影响。
 */
.el-drawer.agent-drawer > .el-drawer__body {
  overflow: visible;
  min-height: 0;
}
</style>

<style scoped>
.agent-shell {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
  /* 面板被拖出抽屉原位置后仍需自身不透明底色，避免与业务页面内容叠加 */
  background: var(--el-bg-color);
  will-change: transform;
}
.agent-head {
  flex: none;
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 12px 0 16px;
  background: var(--el-bg-color);
  border-bottom: 1px solid var(--el-border-color-lighter);
  cursor: grab;
  touch-action: none;
  user-select: none;
}
.agent-head.dragging {
  cursor: grabbing;
}
.agent-head-brand {
  display: flex;
  align-items: center;
  gap: 8px;
}
.agent-head-drag-handle {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
}
.agent-head-drag-icon {
  font-size: 15px;
  color: var(--el-text-color-placeholder);
}
.agent-head-title {
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.01em;
  color: var(--el-text-color-primary);
}
.agent-head-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--el-color-info-light-5);
}
.agent-head-dot.ready {
  background: var(--el-color-success);
}
.agent-head-dot.error {
  background: var(--el-color-danger);
}
.agent-head-actions {
  display: flex;
  align-items: center;
  gap: 2px;
  cursor: default;
}
.agent-icon-btn {
  width: 30px;
  height: 30px;
  padding: 0;
  font-size: 17px;
  color: var(--el-text-color-regular);
}
.agent-icon-btn:hover:not(:disabled) {
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.agent-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
}
.agent-state {
  padding: 32px 20px;
  text-align: center;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.agent-unavailable-title {
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.agent-retry-status-btn {
  margin-top: 12px;
}
.agent-welcome {
  flex: none;
  padding: 34px 20px 8px;
  text-align: center;
}
.agent-welcome-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.agent-welcome-sub {
  margin: 5px 0 0;
  font-size: 12.5px;
  color: var(--el-text-color-secondary);
}
.agent-history {
  flex: 1;
  overflow-y: auto;
  padding: 12px 14px;
  min-height: 0;
}
.agent-history-item {
  display: flex;
  flex-direction: column;
  width: 100%;
  text-align: left;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  background: var(--el-bg-color);
  padding: 9px 12px;
  margin-bottom: 8px;
  cursor: pointer;
  transition: border-color 0.16s ease, background 0.16s ease;
}
.agent-history-item:hover {
  border-color: var(--el-color-primary-light-5);
}
.agent-history-item.active {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
}
.agent-history-title {
  font-size: 13px;
  color: var(--el-text-color-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.agent-history-time {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
  margin-top: 2px;
}
.agent-history-empty {
  color: var(--el-text-color-secondary);
  text-align: center;
  padding: 28px 0;
}
.agent-notice {
  flex: none;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  margin: 10px 14px 0;
  padding: 7px 10px;
  border-radius: 8px;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary-dark-2);
  font-size: 12px;
  line-height: 1.5;
}
.agent-notice[data-kind='warning'] {
  background: var(--el-color-warning-light-9);
  color: var(--el-color-warning);
}
.agent-notice[data-kind='error'] {
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
}
.agent-notice-close {
  border: 0;
  background: transparent;
  color: inherit;
  cursor: pointer;
  line-height: 1;
}
.agent-examples {
  flex: none;
  padding: 4px 16px 14px;
}
.agent-examples-title {
  margin-bottom: 8px;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.agent-examples-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.agent-example-btn {
  text-align: left;
  padding: 8px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-light);
  color: var(--el-text-color-regular);
  font-size: 12.5px;
  line-height: 1.4;
  cursor: pointer;
  transition: border-color 0.16s ease, color 0.16s ease, background 0.16s ease;
}
.agent-example-btn:hover:not(:disabled) {
  border-color: var(--el-color-primary-light-5);
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.agent-example-btn:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}
.agent-footer {
  flex: none;
  padding: 8px 14px 12px;
  border-top: 1px solid var(--el-border-color-lighter);
  background: var(--el-bg-color);
}
.agent-footer-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 5px;
  padding: 0 2px;
}
.agent-char-count,
.agent-info-toggle {
  font-size: var(--el-font-size-extra-small);
  color: var(--el-text-color-placeholder);
}
.agent-info-toggle {
  border: 0;
  background: transparent;
  cursor: pointer;
}
.agent-info-toggle:hover {
  color: var(--el-color-primary);
}
.agent-input-error {
  margin: 4px 2px;
  color: var(--el-color-danger);
  font-size: 12px;
}
.agent-pending-send {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin: 4px 2px;
  font-size: 12px;
  color: var(--el-color-warning);
}
.agent-pending-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.agent-info {
  margin-top: 8px;
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
  font-size: 11.5px;
  line-height: 1.55;
  color: var(--el-text-color-secondary);
}
.agent-info p {
  margin: 0 0 6px;
}
.agent-info p:last-child {
  margin-bottom: 0;
}
.agent-tools-details ul {
  margin: 4px 0 0;
  padding-left: 16px;
}
.agent-tool-title {
  color: var(--el-text-color-regular);
}
</style>
