<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAgentStore } from '@/stores/agent'
import { useAgentContextStore } from '@/stores/agentContext'
import type { AgentArea, AgentGuideLinkVO, AgentPageContextKey } from '@/types/agent'
import { validatedGuideLink } from '@/utils/agent'
import AgentContextBar from './AgentContextBar.vue'
import AgentMessageList from './AgentMessageList.vue'
import AgentRunProgress from './AgentRunProgress.vue'

/**
 * 右下角悬浮助手面板。
 * 关闭面板/切换历史只影响本地显示，不会取消服务端动作；确认只能来自动作卡按钮。
 */
const props = defineProps<{ area: AgentArea }>()
const agent = useAgentStore()
const ctxStore = useAgentContextStore()
const router = useRouter()

const inputText = ref('')
const showHistory = ref(false)
const showInfo = ref(false)
const composing = ref(false)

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
    inputText.value = ''
  },
)

function retryStatus(): void {
  void agent.loadStatus(props.area)
}

async function submit(): Promise<void> {
  if (!canSend.value) return
  const text = inputText.value
  const ok = await agent.sendMessage(text)
  if (ok) inputText.value = ''
}

async function retrySend(): Promise<void> {
  if (agent.sendPhase !== 'uncertain') return
  const ok = await agent.retryPendingSend()
  if (ok) inputText.value = ''
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key !== 'Enter' || event.shiftKey) return
  if (composing.value || event.isComposing) return
  event.preventDefault()
  void submit()
}

function onCompositionStart(): void {
  composing.value = true
}

function onCompositionEnd(): void {
  composing.value = false
}

function pickExample(text: string): void {
  if (!canSend.value) return
  inputText.value = text
}

function onNewConversation(): void {
  showHistory.value = false
  agent.startNewConversation()
  inputText.value = ''
}

async function onSelectConversation(id: number): Promise<void> {
  showHistory.value = false
  await agent.selectConversation(id)
}

function onDismissContext(key: AgentPageContextKey): void {
  ctxStore.dismissKey(key)
}

function onClearContext(): void {
  ctxStore.dismissAll()
}

function onGuideOpen(link: AgentGuideLinkVO): void {
  const target = validatedGuideLink(link)
  if (!target) return
  // 先关面板（不取消任何动作），再导航到已校验的站内目标
  agent.closeDrawer()
  void router.push({ path: target.path, query: target.query })
}

function onReloadPage(): void {
  if (typeof window !== 'undefined' && window.location && typeof window.location.reload === 'function') {
    window.location.reload()
  }
}
</script>

<template>
  <transition name="agent-pop">
    <section v-if="agent.opened" class="agent-panel" role="dialog" aria-label="教师助手" :data-agent-area="area">
      <header class="agent-head">
        <div class="agent-head-brand">
          <span class="agent-head-mark" aria-hidden="true">
            <svg viewBox="0 0 24 24" fill="none">
              <path
                d="M6.5 5.5h11a2.5 2.5 0 0 1 2.5 2.5v7a2.5 2.5 0 0 1-2.5 2.5h-5.2l-3.5 2.5a.6.6 0 0 1-.95-.48V17.5H6.5A2.5 2.5 0 0 1 4 15V8a2.5 2.5 0 0 1 2.5-2.5Z"
                stroke="currentColor"
                stroke-width="1.8"
                stroke-linejoin="round"
              />
              <path d="m15.2 8.6.5 1.4 1.4.5-1.4.5-.5 1.4-.5-1.4-1.4-.5 1.4-.5.5-1.4Z" fill="currentColor" />
            </svg>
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
            class="agent-icon-btn"
            size="small"
            text
            title="历史会话"
            :disabled="!usable"
            @click="showHistory = !showHistory"
          >
            <svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
              <circle cx="10" cy="10" r="7" stroke="currentColor" stroke-width="1.6" />
              <path d="M10 6v4.2l2.8 1.7" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" />
            </svg>
          </el-button>
          <el-button
            class="agent-icon-btn"
            size="small"
            text
            title="新会话"
            :disabled="agent.sendPhase === 'submitting'"
            @click="onNewConversation"
          >
            <svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
              <path d="M10 4.5v11M4.5 10h11" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" />
            </svg>
          </el-button>
          <el-button class="agent-icon-btn" size="small" text title="关闭" @click="agent.closeDrawer()">
            <svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
              <path d="M5.5 5.5l9 9M14.5 5.5l-9 9" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" />
            </svg>
          </el-button>
        </div>
      </header>

      <div class="agent-body">
        <!-- 状态检查/不可用 -->
        <div v-if="!status" class="agent-state">
          <template v-if="phase === 'error'">
            <p>助手状态加载失败，原业务页面不受影响。</p>
            <el-button class="agent-retry-status-btn" size="small" @click="retryStatus">重试状态</el-button>
          </template>
          <p v-else>正在检查助手状态…</p>
        </div>

        <div v-else-if="!usable" class="agent-state">
          <p class="agent-unavailable-title">{{ disabledReasonText || '教师助手暂不可用' }}</p>
          <p class="agent-state-sub">你仍可在原页面正常查询和办理。</p>
          <el-button class="agent-retry-status-btn" size="small" :loading="statusBusy" @click="retryStatus">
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
            size="small"
            text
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
            <div class="agent-welcome-mark" aria-hidden="true">
              <svg viewBox="0 0 32 32" fill="none">
                <path
                  d="M8.5 7.5h15a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3h-7.2l-4.6 3.4a.8.8 0 0 1-1.27-.64V22.5H8.5a3 3 0 0 1-3-3v-9a3 3 0 0 1 3-3Z"
                  stroke="currentColor"
                  stroke-width="1.9"
                  stroke-linejoin="round"
                />
                <path d="m19.8 11.3.72 1.98 1.98.72-1.98.72-.72 1.98-.72-1.98-1.98-.72 1.98-.72.72-1.98Z" fill="currentColor" />
              </svg>
            </div>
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
            @load-older="agent.loadOlderMessages()"
            @action-confirm="agent.confirmAction($event)"
            @action-cancel="agent.cancelAction($event)"
            @action-retry="agent.confirmAction($event)"
            @action-refresh="agent.loadAction($event)"
            @guide-open="onGuideOpen"
            @reload-page="onReloadPage"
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
            size="small"
            type="primary"
            @click="retrySend"
          >
            重试发送（同一请求）
          </el-button>
        </div>

        <div class="agent-composer" :title="sendHint">
          <el-input
            v-model="inputText"
            class="agent-input"
            type="textarea"
            :rows="2"
            resize="none"
            placeholder="描述要查询或办理的事…"
            :disabled="agent.sendPhase === 'submitting' || running"
            @keydown="onKeydown"
            @compositionstart="onCompositionStart"
            @compositionend="onCompositionEnd"
          />
          <el-button
            class="agent-send-btn"
            type="primary"
            size="small"
            :loading="agent.sendPhase === 'submitting'"
            :disabled="!canSend || !inputText.trim()"
            :aria-label="agent.sendPhase === 'submitting' ? '发送中' : '发送'"
            @click="submit"
          >
            <svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
              <path d="M10 15.5v-11M5.5 9 10 4.5 14.5 9" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </el-button>
        </div>

        <div class="agent-footer-meta">
          <span class="agent-char-count">{{ inputText.length }}/{{ agent.maxMessageChars }}</span>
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
    </section>
  </transition>
</template>

<style scoped>
.agent-panel {
  position: fixed;
  right: 28px;
  bottom: 96px;
  z-index: 2000;
  width: min(420px, calc(100vw - 32px));
  height: min(620px, calc(100vh - 136px));
  display: flex;
  flex-direction: column;
  background: #fff;
  border: 1px solid rgba(24, 39, 75, 0.08);
  border-radius: 18px;
  overflow: hidden;
  box-shadow: 0 24px 64px rgba(24, 39, 75, 0.18), 0 4px 14px rgba(24, 39, 75, 0.06);
}
.agent-head {
  flex: none;
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 12px 0 16px;
  background: linear-gradient(100deg, #f5f8ff 0%, #faf9ff 100%);
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.agent-head-brand {
  display: flex;
  align-items: center;
  gap: 8px;
}
.agent-head-mark {
  width: 28px;
  height: 28px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 9px;
  background: linear-gradient(140deg, #3b7bff, #6b56e8);
  color: #fff;
}
.agent-head-mark svg {
  width: 18px;
  height: 18px;
}
.agent-head-title {
  font-size: 15px;
  font-weight: 650;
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
  background: #22c55e;
  box-shadow: 0 0 0 3px rgba(34, 197, 94, 0.14);
}
.agent-head-dot.error {
  background: var(--css-color-danger);
}
.agent-head-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}
.agent-icon-btn {
  width: 30px;
  height: 30px;
  padding: 0;
  color: var(--el-text-color-regular);
}
.agent-icon-btn svg {
  width: 17px;
  height: 17px;
}
.agent-icon-btn:hover:not(:disabled) {
  color: var(--el-color-primary);
  background: rgba(43, 98, 230, 0.08);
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
.agent-state-sub {
  color: var(--el-text-color-secondary);
  margin-top: 6px;
}
.agent-retry-status-btn {
  margin-top: 12px;
}
.agent-welcome {
  flex: none;
  padding: 34px 20px 8px;
  text-align: center;
}
.agent-welcome-mark {
  width: 48px;
  height: 48px;
  margin: 0 auto 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 16px;
  background: linear-gradient(140deg, rgba(59, 123, 255, 0.12), rgba(107, 86, 232, 0.14));
  color: var(--el-color-primary);
}
.agent-welcome-mark svg {
  width: 26px;
  height: 26px;
}
.agent-welcome-title {
  margin: 0;
  font-size: 16px;
  font-weight: 650;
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
  border-radius: 10px;
  background: #fff;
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
  background: #fff6e8;
  color: var(--css-color-warning);
}
.agent-notice[data-kind='error'] {
  background: #fdeff2;
  color: var(--css-color-danger);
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
  border-radius: 10px;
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
  background: #fff;
}
.agent-composer {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 6px 6px 6px 8px;
  border: 1px solid var(--el-border-color);
  border-radius: 14px;
  background: var(--el-fill-color-blank);
  transition: border-color 0.16s ease, box-shadow 0.16s ease;
}
.agent-composer:focus-within {
  border-color: var(--el-color-primary-light-5);
  box-shadow: 0 0 0 3px rgba(43, 98, 230, 0.08);
}
.agent-input {
  flex: 1;
  min-width: 0;
}
.agent-input :deep(.el-textarea__inner) {
  padding: 5px 0;
  border: 0;
  box-shadow: none !important;
  background: transparent;
  font-size: 13px;
  line-height: 1.5;
}
.agent-send-btn {
  flex: none;
  width: 32px;
  height: 32px;
  padding: 0;
  border-radius: 10px;
}
.agent-send-btn svg {
  width: 17px;
  height: 17px;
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
  font-size: 11px;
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
  color: var(--css-color-danger);
  font-size: 12px;
}
.agent-pending-send {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin: 4px 2px;
  font-size: 12px;
  color: var(--css-color-warning);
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
.agent-pop-enter-active,
.agent-pop-leave-active {
  transition: opacity 0.22s ease, transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
}
.agent-pop-enter-from,
.agent-pop-leave-to {
  opacity: 0;
  transform: translateY(14px) scale(0.98);
}
@media (max-width: 640px) {
  .agent-panel {
    right: 16px;
    bottom: 80px;
    width: calc(100vw - 32px);
    height: min(620px, calc(100vh - 108px));
  }
}
</style>
