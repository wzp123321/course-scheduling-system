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
 * 助手抽屉壳（design-detail §10.5.2）。
 * 关闭抽屉/切换历史只影响本地显示，不会取消服务端动作；确认只能来自动作卡按钮。
 */
const props = defineProps<{ area: AgentArea }>()
const agent = useAgentStore()
const ctxStore = useAgentContextStore()
const router = useRouter()

const inputText = ref('')
const showHistory = ref(false)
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

function onVisibleChange(value: boolean): void {
  if (!value) agent.closeDrawer()
}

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
  // 先关抽屉（不取消任何动作），再导航到已校验的站内目标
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
  <el-drawer
    class="agent-drawer"
    :model-value="agent.opened"
    :with-header="false"
    size="520px"
    direction="rtl"
    :append-to-body="true"
    :data-agent-area="area"
    @update:model-value="onVisibleChange"
  >
    <div class="agent-shell">
      <header class="agent-shell-head">
        <div class="agent-shell-title-wrap">
          <div class="agent-shell-title">教师助手</div>
          <div class="agent-shell-sub">
            {{ status?.areaLabel || (area === 'admin' ? '管理后台' : '工作台') }} ·
            模型与写入校验均在服务端完成
            <span v-if="status?.modelConfigured && phase === 'ready'"> · 模型已配置</span>
          </div>
        </div>
        <div class="agent-shell-head-actions">
          <el-button
            class="agent-new-btn"
            size="small"
            text
            :disabled="agent.sendPhase === 'submitting'"
            @click="onNewConversation"
          >
            新会话
          </el-button>
          <el-button class="agent-history-toggle" size="small" text @click="showHistory = !showHistory">
            {{ showHistory ? '返回对话' : `历史（${agent.conversationTotal}）` }}
          </el-button>
          <el-button class="agent-close-btn" size="small" text @click="agent.closeDrawer()">关闭</el-button>
        </div>
      </header>

      <!-- 状态检查/不可用 -->
      <div v-if="!status" class="agent-shell-state">
        <template v-if="phase === 'error'">
          <p>助手状态加载失败，原业务页面不受影响。</p>
          <el-button class="agent-retry-status-btn" size="small" @click="retryStatus">重试状态</el-button>
        </template>
        <p v-else>正在检查助手状态…</p>
      </div>

      <div v-else-if="!usable" class="agent-shell-state">
        <p class="agent-unavailable-title">{{ disabledReasonText || '教师助手暂不可用' }}</p>
        <p class="agent-shell-sub">你仍可在原页面正常查询和办理；助手恢复需要后台配置或稍后重试。</p>
        <el-button class="agent-retry-status-btn" size="small" :loading="statusBusy" @click="retryStatus">
          重试状态
        </el-button>
        <details v-if="tools.length > 0" class="agent-tools-details">
          <summary>当前区域提供的助手能力</summary>
          <ul>
            <li v-for="tool in tools" :key="tool.name">
              <span class="agent-tool-title">{{ tool.title }}</span>
              <span v-if="tool.description">：{{ tool.description }}</span>
            </li>
          </ul>
        </details>
      </div>

      <!-- 可用：历史列表 -->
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

      <!-- 可用：对话 -->
      <template v-else>
        <div v-if="agent.notice" class="agent-notice" :data-kind="agent.notice.kind">
          <span>{{ agent.notice.message }}</span>
          <button type="button" class="agent-notice-close" aria-label="关闭提示" @click="agent.clearNotice()">×</button>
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
          <div class="agent-examples-title">可以这样问（点击只填入输入框，不会自动发送）</div>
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

        <AgentContextBar
          :context="contextSnapshot"
          :disabled="agent.sendPhase === 'submitting'"
          @dismiss="onDismissContext"
          @clear="onClearContext"
        />

        <div class="agent-composer">
          <el-input
            v-model="inputText"
            class="agent-input"
            type="textarea"
            :rows="3"
            resize="none"
            placeholder="描述要查询或办理的事…"
            :disabled="agent.sendPhase === 'submitting' || running"
            @keydown="onKeydown"
            @compositionstart="onCompositionStart"
            @compositionend="onCompositionEnd"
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
          <div class="agent-composer-foot">
            <span class="agent-send-hint">{{ sendHint }}</span>
            <span class="agent-char-count">{{ inputText.length }}/{{ agent.maxMessageChars }}</span>
            <el-button
              class="agent-send-btn"
              type="primary"
              size="small"
              :loading="agent.sendPhase === 'submitting'"
              :disabled="!canSend || !inputText.trim()"
              @click="submit"
            >
              {{ agent.sendPhase === 'submitting' ? '发送中…' : '发送' }}
            </el-button>
          </div>
          <p class="agent-privacy-hint">
            隐私提示：助手只读取当前教师的数据，并把回答所需的最小内容交给模型处理；电话号码、地址等默认打码。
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
      </template>
    </div>
  </el-drawer>
</template>

<style scoped>
.agent-shell {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}
.agent-shell-head {
  flex: none;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  padding: 14px 16px 10px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.agent-shell-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.agent-shell-sub {
  margin: 2px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 11.5px;
  line-height: 1.6;
}
.agent-shell-head-actions {
  flex: none;
  display: flex;
  align-items: center;
  gap: 2px;
}
.agent-shell-state {
  padding: 20px 16px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.agent-unavailable-title {
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.agent-history {
  flex: 1;
  overflow-y: auto;
  padding: 10px 12px;
  min-height: 0;
}
.agent-history-item {
  display: flex;
  flex-direction: column;
  width: 100%;
  text-align: left;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: #fff;
  padding: 7px 10px;
  margin-bottom: 6px;
  cursor: pointer;
}
.agent-history-item.active {
  border-color: var(--el-color-primary);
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
}
.agent-history-empty {
  color: var(--el-text-color-secondary);
  text-align: center;
  padding: 20px 0;
}
.agent-notice {
  flex: none;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  margin: 8px 12px 0;
  padding: 6px 8px;
  border-radius: 6px;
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
.agent-composer {
  flex: none;
  border-top: 1px solid var(--el-border-color-lighter);
  padding: 8px 12px 10px;
}
.agent-input {
  width: 100%;
}
.agent-input-error {
  margin-top: 4px;
  color: var(--css-color-danger);
  font-size: 12px;
}
.agent-pending-send {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 4px;
  font-size: 12px;
  color: var(--css-color-warning);
}
.agent-pending-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.agent-composer-foot {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
}
.agent-send-hint {
  flex: 1;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
  line-height: 1.4;
}
.agent-char-count {
  flex: none;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.agent-send-btn {
  flex: none;
}
.agent-privacy-hint {
  margin: 6px 0 0;
  font-size: 11px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}
.agent-tools-details {
  margin-top: 6px;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.agent-tools-details ul {
  margin: 4px 0 0;
  padding-left: 18px;
  line-height: 1.6;
}
.agent-tool-title {
  color: var(--el-text-color-regular);
}
.agent-examples {
  margin: 4px 0 8px;
}
.agent-examples-title {
  margin-bottom: 6px;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.agent-examples-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.agent-example-btn {
  padding: 4px 10px;
  border: 1px solid var(--el-border-color);
  border-radius: 14px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-regular);
  font-size: 12px;
  line-height: 1.5;
  cursor: pointer;
}
.agent-example-btn:hover:not(:disabled) {
  border-color: var(--el-color-primary);
  color: var(--el-color-primary);
}
.agent-example-btn:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}
</style>
