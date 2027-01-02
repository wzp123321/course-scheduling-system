<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { getLesson } from '@/api/lesson'
import { ApiError } from '@/api/error'
import OperationTimeline from '@/components/OperationTimeline.vue'
import StatusTag from '@/components/StatusTag.vue'
import type { LessonDetailVO } from '@/types/lesson'
import { formatMinutes } from '@/utils/duration'
import { formatYuan } from '@/utils/money'

/**
 * 课次详情抽屉（frontend-design §4.7.4 / 契约 §7.2）：
 * 时段快照四字段 + 实上/少上时长 + 折价 + 课后记录 + 来源与顺延链路 + 对象维度操作记录；
 * 仅展示，补录/修改课后记录通过 emit 交给列表页弹窗处理。管理后台不提供 PENDING 的完成/部分/请假入口。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    lessonId?: number | null
  }>(),
  { lessonId: null },
)

const emit = defineEmits<{
  (e: 'edit-note', detail: LessonDetailVO): void
}>()

const detail = ref<LessonDetailVO | null>(null)
const loading = ref(false)
let seq = 0

/** 状态为已完成 / 部分上课时才允许补录 / 修改课后记录 */
const canEditNote = computed(() => {
  const d = detail.value
  return !!d && (d.status === 'COMPLETED' || d.status === 'PARTIAL')
})

const dateText = computed(() => {
  const d = detail.value
  if (!d) return '—'
  return d.lessonDate ?? '—（无日期）'
})

const slotText = computed(() => {
  const d = detail.value
  if (!d) return '—'
  return `${d.slotName} ${d.slotStart}-${d.slotEnd}`
})

const originText = computed(() => {
  const d = detail.value
  if (!d) return '—'
  const parts: string[] = [d.originTypeLabel || d.originType || '—']
  if (d.originLessonDate) parts.push(`原记录日期 ${d.originLessonDate}`)
  else if (d.originLessonId !== null && d.originLessonId !== undefined) parts.push(`来源课次 #${d.originLessonId}`)
  return parts.join(' · ')
})

const actualText = computed(() => {
  const d = detail.value
  return d?.actualMinutes !== null && d?.actualMinutes !== undefined ? formatMinutes(d.actualMinutes) : '—'
})

const deductionText = computed(() => {
  const d = detail.value
  if (!d || !(d.deductionAmount > 0)) return '—'
  return `${formatYuan(d.deductionAmount)}（${d.deductionStateLabel ?? '—'}）`
})

const billingText = computed(() => {
  const d = detail.value
  if (!d) return '—'
  if (d.billId === null || d.billId === undefined) return '未计费'
  return `${d.billMonth ?? '—'} 收费单${d.isMakeup ? '（顺延继承，不重复计费）' : ''}`
})

const reload = async (): Promise<void> => {
  const id = props.lessonId
  if (id === undefined || id === null) {
    detail.value = null
    return
  }
  const my = ++seq
  loading.value = true
  try {
    const res = await getLesson(id)
    if (my !== seq) return
    detail.value = res
  } catch (err) {
    // 40401（课次不存在 / 跨教师）：请求层已提示，关闭抽屉（设计拟稿）
    if (err instanceof ApiError && err.code === 40401 && my === seq) {
      detail.value = null
      visible.value = false
    }
  } finally {
    if (my === seq) loading.value = false
  }
};

watch(
  [visible, () => props.lessonId],
  ([show]) => {
    if (show) void reload()
  },
  { immediate: true },
)

defineExpose({ reload })
</script>

<template>
  <el-drawer v-model="visible" size="600px" :with-header="false" append-to-body>
    <div class="lesson-drawer" v-loading="loading">
      <template v-if="detail">
        <div class="drawer-title">
          <span>{{ detail.studentName }} · {{ detail.subjectName }}</span>
          <StatusTag kind="lesson" :code="detail.status" :label="detail.statusLabel" :paused="detail.pausedPending" />
          <span class="push"></span>
          <el-button v-if="canEditNote" link type="primary" class="link-btn" @click="emit('edit-note', detail)">
            {{ detail.note ? '修改课后记录' : '补录课后记录' }}
          </el-button>
          <el-button link class="link-btn" @click="visible = false">关闭</el-button>
        </div>

        <el-descriptions :column="2" border class="lesson-desc">
          <el-descriptions-item label="日期">
            <span class="num">{{ dateText }}</span>
            <el-tag v-if="detail.isMakeup" type="warning" effect="light" class="desc-tag">顺延课次</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="时段（快照）">
            <span class="num">{{ slotText }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            <StatusTag kind="lesson" :code="detail.status" :label="detail.statusLabel" :paused="detail.pausedPending" />
          </el-descriptions-item>
          <el-descriptions-item label="来源">{{ originText }}</el-descriptions-item>
          <el-descriptions-item label="计划时长">
            <span class="num">{{ formatMinutes(detail.plannedMinutes) }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="实上 / 少上">
            <span class="num">{{ actualText }} / {{ formatMinutes(detail.shortMinutes) }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="少上折价" :span="2">
            <span :class="detail.deductionAmount > 0 ? 'num warn-text' : 'muted'">{{ deductionText }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="计费归属" :span="2">{{ billingText }}</el-descriptions-item>
          <el-descriptions-item label="留痕说明" :span="2">{{ detail.remark || '—' }}</el-descriptions-item>
          <el-descriptions-item label="课后记录" :span="2">
            <template v-if="detail.note">
              <div v-if="detail.note.content" class="note-line">内容：{{ detail.note.content }}</div>
              <div v-if="detail.note.homework" class="note-line">作业：{{ detail.note.homework }}</div>
              <div v-if="detail.note.feedback" class="note-line">反馈：{{ detail.note.feedback }}</div>
              <div class="cell-sub note-time">更新于 {{ detail.note.updatedAt }}</div>
            </template>
            <span v-else class="muted">暂无课后记录</span>
          </el-descriptions-item>
        </el-descriptions>

        <div class="drawer-sec">
          <div class="drawer-sec-title">操作记录</div>
          <OperationTimeline :logs="detail.operationLogs ?? []" />
        </div>
      </template>
      <div v-else-if="!loading" class="empty-line">暂无课次信息</div>
    </div>
  </el-drawer>
</template>

<style scoped>
.lesson-drawer {
  min-height: 120px;
  padding-right: 4px;
}
.lesson-desc {
  margin-top: 14px;
}
.desc-tag {
  margin-left: 8px;
}
.note-line {
  line-height: 1.8;
  color: var(--el-text-color-primary);
  font-size: 13px;
}
.note-time {
  margin-top: 2px;
}
.warn-text {
  color: var(--el-color-warning-dark-2);
}
</style>
