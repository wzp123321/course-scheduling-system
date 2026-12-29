<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  assistFeedback,
  listMyFeedback,
  replyFeedback,
  submitFeedback,
} from '@/api/feedback'
import type {
  FeedbackAssistVO,
  FeedbackCategory,
  FeedbackRecord,
  FeedbackStatus,
} from '@/types/feedback'

/**
 * 使用反馈入口：教师填写反馈，AI 可先追问补全信息；提交后可在「我的反馈」查看状态、
 * 开发者回复并继续追加说明，形成提交—处理—反馈闭环。
 */
const visible = defineModel<boolean>({ default: false })

const categoryLabels: Record<string, string> = {
  BUG: '问题反馈',
  SUGGESTION: '功能建议',
  OTHER: '其他',
}
const statusLabels: Record<string, string> = {
  NEW: '待处理',
  TRIAGED: '已受理',
  IN_PROGRESS: '处理中',
  RESOLVED: '已解决',
  CLOSED: '已关闭',
}
const statusTypes: Record<FeedbackStatus, 'info' | 'warning' | 'primary' | 'success' | 'danger'> = {
  NEW: 'info',
  TRIAGED: 'warning',
  IN_PROGRESS: 'primary',
  RESOLVED: 'success',
  CLOSED: 'info',
}

function statusType(status: string): 'info' | 'warning' | 'primary' | 'success' | 'danger' {
  return statusTypes[status as FeedbackStatus] ?? 'info'
}

function statusLabel(status: string): string {
  return statusLabels[status] ?? status
}

function categoryLabel(category: string): string {
  return categoryLabels[category] ?? category
}

const activeTab = ref<'submit' | 'mine'>('submit')
const form = reactive({
  category: 'BUG' as FeedbackCategory,
  title: '',
  content: '',
  contact: '',
})
const pageContext = ref('')
const assist = ref<FeedbackAssistVO | null>(null)
const answers = ref<string[]>([])
const assisting = ref(false)
const submitting = ref(false)
const mine = ref<FeedbackRecord[]>([])
const loadingMine = ref(false)
const replyDrafts = reactive<Record<number, string>>({})
const replyingId = ref<number | null>(null)

watch(visible, (show) => {
  if (!show) return
  resetForm()
  activeTab.value = 'submit'
  pageContext.value = `${window.location.pathname}${window.location.search}`
  void loadMine()
})

function resetForm(): void {
  form.category = 'BUG'
  form.title = ''
  form.content = ''
  form.contact = ''
  assist.value = null
  answers.value = []
  assisting.value = false
  submitting.value = false
}

async function loadMine(): Promise<void> {
  loadingMine.value = true
  try {
    mine.value = await listMyFeedback()
  } catch {
    // 请求层统一提示
  } finally {
    loadingMine.value = false
  }
}

async function runAssist(): Promise<void> {
  if (assisting.value) return
  if (!form.title.trim() && !form.content.trim()) {
    ElMessage.warning('请先填写标题或描述，再让 AI 帮你梳理问题')
    return
  }
  assisting.value = true
  try {
    const result = await assistFeedback({
      category: form.category,
      title: form.title.trim(),
      content: form.content.trim(),
    })
    assist.value = result
    answers.value = result.questions.map(() => '')
  } catch {
    // 请求层统一提示
  } finally {
    assisting.value = false
  }
}

async function submit(): Promise<void> {
  if (submitting.value) return
  if (!form.title.trim()) {
    ElMessage.warning('请填写反馈标题')
    return
  }
  if (!form.content.trim()) {
    ElMessage.warning('请填写问题或建议')
    return
  }
  const aiQuestions: string[] = []
  const aiAnswers: string[] = []
  if (assist.value) {
    assist.value.questions.forEach((question, index) => {
      const answer = (answers.value[index] ?? '').trim()
      if (answer) {
        aiQuestions.push(question)
        aiAnswers.push(answer)
      }
    })
  }
  submitting.value = true
  try {
    await submitFeedback({
      category: form.category,
      title: form.title.trim(),
      content: form.content.trim(),
      contact: form.contact.trim() || undefined,
      pageContext: pageContext.value || undefined,
      aiQuestions,
      aiAnswers,
    })
    ElMessage.success('反馈已提交，可在「我的反馈」查看处理进度')
    resetForm()
    activeTab.value = 'mine'
    await loadMine()
  } catch {
    // 请求层统一提示
  } finally {
    submitting.value = false
  }
}

async function sendReply(item: FeedbackRecord): Promise<void> {
  const content = (replyDrafts[item.id] ?? '').trim()
  if (!content) {
    ElMessage.warning('请填写补充说明')
    return
  }
  replyingId.value = item.id
  try {
    const updated = await replyFeedback(item.id, { content })
    const index = mine.value.findIndex((row) => row.id === item.id)
    if (index >= 0) mine.value[index] = updated
    replyDrafts[item.id] = ''
    ElMessage.success('补充说明已发送')
  } catch {
    // 请求层统一提示
  } finally {
    replyingId.value = null
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="使用反馈" width="760px" top="6vh" append-to-body>
    <el-tabs v-model="activeTab">
      <el-tab-pane label="提交反馈" name="submit">
        <el-form label-position="top" @submit.prevent="submit">
          <el-form-item label="反馈类别">
            <el-radio-group v-model="form.category" :disabled="submitting">
              <el-radio-button value="BUG">问题反馈</el-radio-button>
              <el-radio-button value="SUGGESTION">功能建议</el-radio-button>
              <el-radio-button value="OTHER">其他</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="标题" required>
            <el-input
              v-model="form.title"
              maxlength="100"
              show-word-limit
              clearable
              placeholder="用一句话概括问题或建议"
              :disabled="submitting"
            />
          </el-form-item>
          <el-form-item label="问题或建议" required>
            <el-input
              v-model="form.content"
              type="textarea"
              :rows="4"
              maxlength="2000"
              show-word-limit
              placeholder="请描述你遇到的场景、期望结果或具体建议"
              :disabled="submitting"
            />
          </el-form-item>
          <el-form-item label="联系方式（选填）">
            <el-input
              v-model="form.contact"
              maxlength="100"
              clearable
              placeholder="手机号 / 微信等，方便开发者进一步确认"
              :disabled="submitting"
            />
          </el-form-item>

          <div class="assist-box">
            <div class="assist-head">
              <div>
                <div class="assist-title">AI 辅助提问</div>
                <div class="assist-sub">先让 AI 帮你补全复现步骤或需求场景，开发者更容易理解并处理。</div>
              </div>
              <el-button type="primary" plain :loading="assisting" :disabled="submitting" @click="runAssist">
                AI 帮我梳理
              </el-button>
            </div>
            <template v-if="assist">
              <el-alert :type="assist.aiUsed ? 'success' : 'info'" :closable="false" :title="assist.notice" />
              <div v-for="(question, index) in assist.questions" :key="index" class="assist-question">
                <div class="assist-q">{{ index + 1 }}. {{ question }}</div>
                <el-input
                  v-model="answers[index]"
                  type="textarea"
                  :rows="2"
                  maxlength="1000"
                  placeholder="选填：补充你的回答"
                  :disabled="submitting"
                />
              </div>
            </template>
          </div>
        </el-form>
        <div class="dialog-actions">
          <el-button :disabled="submitting" @click="visible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="submit">提交反馈</el-button>
        </div>
      </el-tab-pane>

      <el-tab-pane label="我的反馈" name="mine">
        <div class="mine-toolbar">
          <span class="muted">共 {{ mine.length }} 条反馈，状态由开发者处理并同步</span>
          <el-button :loading="loadingMine" size="small" @click="loadMine">刷新</el-button>
        </div>
        <div v-if="mine.length === 0 && !loadingMine" class="empty-line">还没有提交过反馈</div>
        <div v-else class="mine-list">
          <div v-for="item in mine" :key="item.id" class="feedback-card">
            <div class="feedback-head">
              <div class="feedback-title">{{ item.title }}</div>
              <el-tag :type="statusType(item.status)" effect="light">
                {{ statusLabel(item.status) }}
              </el-tag>
            </div>
            <div class="feedback-meta">
              <span>{{ categoryLabel(item.category) }}</span>
              <span>提交于 {{ item.createdAt }}</span>
              <span v-if="item.updatedAt !== item.createdAt">更新于 {{ item.updatedAt }}</span>
            </div>
            <div class="feedback-body">{{ item.content }}</div>
            <div v-if="item.aiQuestions && item.aiQuestions.length > 0" class="feedback-extra">
              <div class="extra-title">AI 追问与补充</div>
              <div v-for="(question, index) in item.aiQuestions" :key="index" class="extra-line">
                <span class="muted">{{ question }}</span>
                <span v-if="item.aiAnswers[index]">：{{ item.aiAnswers[index] }}</span>
              </div>
            </div>
            <div v-if="item.developerNote" class="feedback-note">处理备注：{{ item.developerNote }}</div>
            <div v-if="item.replies && item.replies.length > 0" class="reply-list">
              <div v-for="(reply, index) in item.replies" :key="index" class="reply-line">
                <span class="reply-author">{{ reply.author === 'DEVELOPER' ? '开发者' : '我' }}</span>
                <span>{{ reply.content }}</span>
                <span class="muted reply-time">{{ reply.createdAt }}</span>
              </div>
            </div>
            <div class="reply-box">
              <el-input
                v-model="replyDrafts[item.id]"
                type="textarea"
                :rows="2"
                maxlength="1000"
                placeholder="补充说明或回复开发者"
                :disabled="replyingId === item.id"
              />
              <el-button
                type="primary"
                plain
                :loading="replyingId === item.id"
                @click="sendReply(item)"
              >
                发送
              </el-button>
            </div>
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>
  </el-dialog>
</template>

<style scoped>
.assist-box {
  margin-bottom: 12px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-lighter);
}
.assist-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}
.assist-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.assist-sub {
  margin-top: 2px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}
.assist-question {
  margin-top: 10px;
}
.assist-q {
  margin-bottom: 4px;
  font-size: 13px;
  line-height: 1.5;
  color: var(--el-text-color-primary);
}
.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 12px;
}
.mine-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}
.mine-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-height: 56vh;
  overflow: auto;
}
.feedback-card {
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
}
.feedback-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.feedback-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.feedback-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.feedback-body {
  margin-top: 8px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-primary);
  white-space: pre-wrap;
}
.feedback-extra {
  margin-top: 8px;
  padding: 8px;
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-lighter);
  font-size: 12px;
  line-height: 1.7;
}
.extra-title {
  font-weight: 600;
  color: var(--el-text-color-secondary);
}
.extra-line {
  margin-top: 2px;
}
.feedback-note {
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-regular);
}
.reply-list {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--el-border-color-lighter);
  font-size: 12px;
  line-height: 1.7;
}
.reply-line {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  color: var(--el-text-color-primary);
}
.reply-author {
  font-weight: 600;
  color: var(--el-color-primary);
}
.reply-time {
  margin-left: auto;
}
.reply-box {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  margin-top: 10px;
}
</style>
