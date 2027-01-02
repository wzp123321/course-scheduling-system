<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { listFeedbackInbox, updateFeedbackInbox } from '@/api/feedback'
import type {
  FeedbackCategory,
  FeedbackInboxUpdateReq,
  FeedbackRecord,
  FeedbackStatus,
} from '@/types/feedback'

/**
 * 开发者收件箱：教师账号登录后需再提供开发者口令（X-Feedback-Inbox-Token），
 * 可跨教师查看全部反馈、筛选处理、更新状态并回复用户。
 */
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
const statusOptions: FeedbackStatus[] = ['NEW', 'TRIAGED', 'IN_PROGRESS', 'RESOLVED', 'CLOSED']
const categoryOptions: FeedbackCategory[] = ['BUG', 'SUGGESTION', 'OTHER']

const statusType = (status: string): 'info' | 'warning' | 'primary' | 'success' | 'danger' => {
  return statusTypes[status as FeedbackStatus] ?? 'info'
};

const statusLabel = (status: string): string => {
  return statusLabels[status] ?? status
};

const categoryLabel = (category: string): string => {
  return categoryLabels[category] ?? category
};

const token = ref(import.meta.env.DEV ? 'dev-feedback-inbox' : '')
const connected = ref(false)
const loading = ref(false)
const list = ref<FeedbackRecord[]>([])
const query = reactive({
  status: '' as FeedbackStatus | '',
  category: '' as FeedbackCategory | '',
  keyword: '',
})
const current = ref<FeedbackRecord | null>(null)
const dialogVisible = ref(false)
const saving = ref(false)
const editForm = reactive({
  status: 'NEW' as FeedbackStatus,
  developerNote: '',
  reply: '',
})

onMounted(() => {
  if (token.value) void load()
})

// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
async function load(): Promise<void> {
  if (!token.value.trim()) {
    ElMessage.warning('请输入开发者收件箱口令')
    return
  }
  loading.value = true
  try {
    list.value = await listFeedbackInbox(token.value.trim(), {
      status: query.status || undefined,
      category: query.category || undefined,
      keyword: query.keyword.trim() || undefined,
    })
    connected.value = true
  } catch {
    connected.value = false
    list.value = []
  } finally {
    loading.value = false
  }
}

const openDetail = (row: FeedbackRecord): void => {
  current.value = row
  editForm.status = (row.status as FeedbackStatus) || 'NEW'
  editForm.developerNote = row.developerNote ?? ''
  editForm.reply = ''
  dialogVisible.value = true
};

const save = async (): Promise<void> => {
  const record = current.value
  if (!record || saving.value) return
  saving.value = true
  try {
    const req: FeedbackInboxUpdateReq = {
      status: editForm.status,
      developerNote: editForm.developerNote.trim(),
      reply: editForm.reply.trim() || undefined,
    }
    const updated = await updateFeedbackInbox(token.value.trim(), record.id, req)
    const index = list.value.findIndex((row) => row.id === record.id)
    if (index >= 0) list.value[index] = updated
    current.value = updated
    editForm.reply = ''
    ElMessage.success('反馈处理已保存')
    dialogVisible.value = false
  } catch {
    // 请求层统一提示
  } finally {
    saving.value = false
  }
};
</script>

<template>
  <div class="panel panel-fill">
    <div class="panel-head br">
      <div class="filters">
        <el-input
          v-model="token"
          type="password"
          show-password
          clearable
          maxlength="128"
          placeholder="开发者收件箱口令"
          style="width: 220px"
          @keyup.enter="load"
        />
        <el-button type="primary" :loading="loading" @click="load">连接收件箱</el-button>
      </div>
      <div class="push"></div>
      <span v-if="connected" class="muted">共 {{ list.length }} 条反馈</span>
    </div>

    <div class="inbox-filters">
      <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 130px" @change="load">
        <el-option v-for="item in statusOptions" :key="item" :label="statusLabels[item]" :value="item" />
      </el-select>
      <el-select v-model="query.category" placeholder="全部类别" clearable style="width: 130px" @change="load">
        <el-option v-for="item in categoryOptions" :key="item" :label="categoryLabels[item]" :value="item" />
      </el-select>
      <el-input
        v-model="query.keyword"
        clearable
        maxlength="20"
        placeholder="搜索标题、内容或教师"
        style="width: 220px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-button @click="load">查询</el-button>
    </div>

    <div class="table-scroll">
      <el-table :data="list" v-loading="loading" row-key="id" height="100%" empty-text="暂无反馈">
        <el-table-column type="index" label="序号" width="60" align="center" />
        <el-table-column label="标题" min-width="220">
          <template #default="{ row }">
            <el-button link type="primary" class="link-btn" @click="openDetail(row)">{{ row.title }}</el-button>
            <div class="cell-sub">{{ row.content }}</div>
          </template>
        </el-table-column>
        <el-table-column label="教师" width="120">
          <template #default="{ row }">{{ row.teacherName || '—' }}</template>
        </el-table-column>
        <el-table-column label="类别" width="100">
          <template #default="{ row }">{{ categoryLabel(row.category) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" effect="light">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="170" prop="updatedAt" />
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" class="link-btn" @click="openDetail(row)">处理</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dialogVisible" title="处理反馈" width="760px" top="6vh">
      <template v-if="current">
        <div class="detail-head">
          <div class="detail-title">{{ current.title }}</div>
          <el-tag :type="statusType(current.status)" effect="light">
            {{ statusLabel(current.status) }}
          </el-tag>
        </div>
        <div class="detail-meta">
          <span>{{ categoryLabel(current.category) }}</span>
          <span>教师：{{ current.teacherName || current.teacherId }}</span>
          <span v-if="current.contact">联系方式：{{ current.contact }}</span>
          <span>提交于 {{ current.createdAt }}</span>
        </div>
        <div v-if="current.pageContext" class="detail-muted">提交页面：{{ current.pageContext }}</div>
        <div class="detail-content">{{ current.content }}</div>
        <div v-if="current.aiQuestions && current.aiQuestions.length > 0" class="detail-block">
          <div class="block-title">AI 追问与用户补充</div>
          <div v-for="(question, index) in current.aiQuestions" :key="index" class="qa-line">
            <div class="muted">{{ question }}</div>
            <div>{{ current.aiAnswers[index] || '（未回答）' }}</div>
          </div>
        </div>
        <div v-if="current.replies && current.replies.length > 0" class="detail-block">
          <div class="block-title">往来消息</div>
          <div v-for="(reply, index) in current.replies" :key="index" class="reply-line">
            <span class="reply-author">{{ reply.author === 'DEVELOPER' ? '开发者' : '用户' }}</span>
            <span>{{ reply.content }}</span>
            <span class="muted reply-time">{{ reply.createdAt }}</span>
          </div>
        </div>

        <el-form label-position="top" class="edit-form">
          <el-form-item label="处理状态">
            <el-select v-model="editForm.status" style="width: 100%" :disabled="saving">
              <el-option v-for="item in statusOptions" :key="item" :label="statusLabels[item]" :value="item" />
            </el-select>
          </el-form-item>
          <el-form-item label="开发者备注（仅收件箱可见）">
            <el-input
              v-model="editForm.developerNote"
              type="textarea"
              :rows="2"
              maxlength="1000"
              show-word-limit
              :disabled="saving"
            />
          </el-form-item>
          <el-form-item label="回复用户（选填）">
            <el-input
              v-model="editForm.reply"
              type="textarea"
              :rows="3"
              maxlength="1000"
              show-word-limit
              placeholder="填写后会出现在用户的「我的反馈」中"
              :disabled="saving"
            />
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存处理</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.inbox-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.detail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.detail-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.detail-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.detail-muted {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.detail-content {
  margin-top: 12px;
  padding: 10px;
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-lighter);
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
}
.detail-block {
  margin-top: 12px;
  font-size: 13px;
  line-height: 1.6;
}
.block-title {
  margin-bottom: 6px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.qa-line {
  margin-top: 6px;
  padding: 6px 8px;
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-lighter);
}
.reply-line {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 4px;
}
.reply-author {
  font-weight: 600;
  color: var(--el-color-primary);
}
.reply-time {
  margin-left: auto;
  font-size: 12px;
}
.edit-form {
  margin-top: 14px;
}
</style>
