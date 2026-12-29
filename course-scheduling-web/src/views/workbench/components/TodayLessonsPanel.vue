<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { WorkbenchLessonVO } from '@/types/workbench'
import LessonActionButtons from '@/components/LessonActionButtons.vue'

/**
 * 今日课表：按时间排列，完成后收起操作，只把还能办理的课次留出按钮。
 * 所有课次数据与办理动作都来自现有工作台接口，组件不自行改状态。
 */
const props = defineProps<{
  lessons: WorkbenchLessonVO[]
  date: string
  loading: boolean
  guidedLessonId?: number | null
  dayLabel?: string
}>()

const emit = defineEmits<{
  (e: 'complete', lesson: WorkbenchLessonVO): void
  (e: 'partial', lesson: WorkbenchLessonVO): void
  (e: 'leave', lesson: WorkbenchLessonVO): void
  (e: 'batch-complete', lessonIds: number[]): void
  (e: 'batch-leave', lessonIds: number[]): void
}>()

const panelTitle = computed(() =>
  props.dayLabel && props.dayLabel !== '今天' ? '当天课表' : '今日课表',
)
const rows = computed(() => props.lessons)
const operableRows = computed(() => rows.value.filter((lesson) => lesson.operable))
const selectedIds = ref<Set<number>>(new Set())
const selectedLessonIds = computed(() => Array.from(selectedIds.value))
const allSelected = computed(
  () => operableRows.value.length > 0 && selectedIds.value.size === operableRows.value.length,
)

watch(
  () => operableRows.value.map((lesson) => lesson.lessonId).join(','),
  () => {
    const allowed = new Set(operableRows.value.map((lesson) => lesson.lessonId))
    selectedIds.value = new Set(Array.from(selectedIds.value).filter((id) => allowed.has(id)))
  },
)

function toggleSelected(id: number, checked: boolean): void {
  const next = new Set(selectedIds.value)
  if (checked) next.add(id)
  else next.delete(id)
  selectedIds.value = next
}

function onCheckChange(id: number, checked: string | number | boolean): void {
  toggleSelected(id, checked === true)
}

function toggleAll(checked: boolean): void {
  selectedIds.value = checked ? new Set(operableRows.value.map((lesson) => lesson.lessonId)) : new Set()
}

function emitBatch(action: 'complete' | 'leave'): void {
  if (selectedLessonIds.value.length === 0) return
  if (action === 'complete') emit('batch-complete', selectedLessonIds.value)
  else emit('batch-leave', selectedLessonIds.value)
}
const recorded = computed(
  () => rows.value.filter((lesson) => lesson.status === 'COMPLETED' || lesson.status === 'PARTIAL').length,
)
const total = computed(() => rows.value.length)
const percent = computed(() => (total.value > 0 ? Math.round((recorded.value / total.value) * 100) : 0))

function timeText(value: string | null | undefined): string {
  return value ? value.slice(0, 5) : '—'
}

function statusTone(status: string): string {
  if (status === 'COMPLETED') return 'success'
  if (status === 'PARTIAL') return 'warning'
  if (status === 'PENDING') return 'neutral'
  return 'muted'
}

function lessonMeta(lesson: WorkbenchLessonVO): string {
  if (lesson.status === 'PARTIAL' && lesson.actualMinutes !== null) {
    return `实上 ${lesson.actualMinutes} 分钟${lesson.shortMinutes > 0 ? ` · 少上 ${lesson.shortMinutes} 分钟` : ''}`
  }
  if (lesson.actualMinutes !== null) return `实上 ${lesson.actualMinutes} 分钟`
  return `${lesson.plannedMinutes} 分钟`
}

function rowClass(lesson: WorkbenchLessonVO): Record<string, boolean> {
  return {
    'agent-guided-lesson': props.guidedLessonId === lesson.lessonId,
    'is-actionable': lesson.operable,
  }
}
</script>

<template>
  <section class="tl-card" :aria-label="panelTitle">
    <header class="tl-head">
      <div>
        <h2>{{ panelTitle }}</h2>
        <p>按上课时间排列</p>
      </div>
      <div class="tl-progress" aria-label="当日记录进度">
        <span>已记录</span>
        <span class="tl-track"><i :style="{ width: `${percent}%` }" /></span>
        <strong>{{ recorded }} / {{ total }}</strong>
      </div>
    </header>

    <div v-if="operableRows.length > 0" class="tl-batch">
      <el-checkbox :model-value="allSelected" :indeterminate="selectedIds.size > 0 && !allSelected" @change="toggleAll">
        全选可办理
      </el-checkbox>
      <span class="tl-batch-count">已选 {{ selectedIds.size }} / {{ operableRows.length }} 节</span>
      <el-button size="small" type="primary" :disabled="selectedIds.size === 0" @click="emitBatch('complete')">
        批量完成
      </el-button>
      <el-button size="small" :disabled="selectedIds.size === 0" @click="emitBatch('leave')">批量请假</el-button>
    </div>

    <div v-loading="loading" class="tl-body">
      <div v-if="!loading && total === 0" class="tl-empty">
        <p>{{ props.dayLabel ?? '今天' }}没有课</p>
        <span>新排的课程会出现在这里</span>
      </div>

      <article
        v-for="lesson in rows"
        :key="lesson.lessonId"
        :class="['tl-row', rowClass(lesson)]"
        :data-lesson-id="lesson.lessonId"
      >
        <div class="tl-time">
          <strong>{{ timeText(lesson.slotStart) }}</strong>
          <span>{{ timeText(lesson.slotEnd) }}</span>
        </div>

        <div class="tl-main">
          <div class="tl-title">
            <span class="tl-avatar">{{ lesson.studentName.slice(0, 1) }}</span>
            <span class="tl-name">{{ lesson.studentName }}</span>
            <span class="tl-subject">{{ lesson.subjectName }}</span>
            <span v-if="lesson.isMakeup" class="tl-makeup">顺延</span>
          </div>
          <p class="tl-meta">
            <span>{{ lessonMeta(lesson) }}</span>
            <span v-if="lesson.operable" class="tl-need">待记录</span>
          </p>
        </div>

        <div class="tl-status">
          <el-checkbox
            v-if="lesson.operable"
            :model-value="selectedIds.has(lesson.lessonId)"
            :aria-label="`选择${lesson.studentName}的课次`"
            @change="onCheckChange(lesson.lessonId, $event)"
          />
          <span :class="['tl-status-text', `tone-${statusTone(lesson.status)}`]">
            <i class="tl-dot" />
            {{ lesson.statusLabel }}
          </span>
        </div>

        <div class="tl-actions">
          <LessonActionButtons
            :operable="lesson.operable"
            emphasized
            @complete="emit('complete', lesson)"
            @partial="emit('partial', lesson)"
            @leave="emit('leave', lesson)"
          />
          <span v-if="!lesson.operable && lesson.status === 'PENDING'" class="tl-note">未到操作范围</span>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
.tl-card {
  display: flex;
  min-width: 0;
  flex-direction: column;
  border: 1px solid var(--wbv-line, #e7e5df);
  border-radius: 8px;
  background: var(--wbv-panel, #fff);
  overflow: hidden;
}
.tl-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 18px;
  padding: 12px 14px 10px;
}
.tl-head h2 {
  margin: 0 0 4px;
  color: var(--wbv-text, #252a31);
  font-size: 15px;
  font-weight: 650;
}
.tl-head p {
  margin: 0;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
}
.tl-progress {
  display: flex;
  flex: 0 0 auto;
  align-items: center;
  gap: 8px;
  padding-top: 2px;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  white-space: nowrap;
}
.tl-progress strong {
  color: var(--wbv-text-2, #656c75);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.tl-batch {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 14px;
  border-top: 1px solid var(--wbv-line-soft, #efede8);
  background: var(--el-fill-color-lighter);
}
.tl-batch-count {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-right: auto;
}
.tl-track {
  display: block;
  width: 76px;
  height: 4px;
  overflow: hidden;
  border-radius: 3px;
  background: #ecebe6;
}
.tl-track i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: #5f86d9;
  transition: width 0.2s ease;
}
.tl-body {
  min-height: 160px;
  border-top: 1px solid var(--wbv-line-soft, #efede8);
}
.tl-row {
  display: grid;
  grid-template-columns: 58px minmax(160px, 1fr) 102px auto;
  align-items: center;
  column-gap: 16px;
  min-height: 64px;
  padding: 8px 14px;
  border-bottom: 1px solid var(--wbv-line-soft, #efede8);
  transition: background 0.15s;
}
.tl-row:last-child {
  border-bottom: 0;
}
.tl-row:hover {
  background: #fbfbf8;
}
.tl-row.is-actionable {
  background: #f8fafe;
  box-shadow: inset 2px 0 0 var(--el-color-primary-light-7);
}
.tl-row.agent-guided-lesson {
  position: relative;
  z-index: 1;
  overflow: hidden;
  outline: 2px solid var(--el-color-primary-light-5);
  outline-offset: -2px;
}
.tl-time {
  display: flex;
  flex-direction: column;
  gap: 4px;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  line-height: 1.2;
}
.tl-time strong {
  color: var(--wbv-text-2, #656c75);
  font-size: 13px;
  font-weight: 600;
}
.tl-main {
  min-width: 0;
}
.tl-title {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.tl-avatar {
  display: inline-grid;
  width: 26px;
  height: 26px;
  flex: 0 0 auto;
  place-items: center;
  border-radius: 50%;
  background: #e9ebee;
  color: #68717d;
  font-size: 11px;
  font-weight: 600;
}
.tl-name {
  overflow: hidden;
  color: var(--wbv-text, #252a31);
  font-size: 14px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.tl-subject {
  flex: 0 0 auto;
  padding: 2px 7px;
  border: 1px solid #e3e5e9;
  border-radius: 3px;
  color: var(--wbv-text-2, #656c75);
  font-size: 11px;
  line-height: 1.4;
}
.tl-makeup {
  flex: 0 0 auto;
  color: #a55a00;
  font-size: 11px;
}
.tl-meta {
  display: flex;
  align-items: center;
  gap: 9px;
  margin: 7px 0 0 34px;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 12px;
}
.tl-need {
  color: #a55a00;
}
.tl-status {
  display: flex;
  align-items: center;
}
.tl-status-text {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  white-space: nowrap;
}
.tl-dot {
  width: 5px;
  height: 5px;
  flex: 0 0 auto;
  border-radius: 50%;
  background: currentColor;
}
.tone-success {
  color: #3f7a58;
}
.tone-warning {
  color: #a55a00;
}
.tone-neutral {
  color: var(--wbv-text-2, #656c75);
}
.tone-muted {
  color: var(--wbv-text-3, #9a9b96);
}
.tl-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
  min-width: 182px;
}
.tl-btn {
  height: 27px;
  padding: 0 10px;
  font-size: 12px;
}
.tl-btn-outline {
  border-color: #d5dfef;
  background: #fff;
  color: #255fbf;
}
.tl-btn-outline:hover {
  border-color: #9cb5e4;
  background: #f5f8ff;
  color: #255fbf;
}
.tl-quiet {
  padding: 0 3px;
  color: var(--wbv-text-2, #656c75);
  font-size: 12px;
}
.tl-note {
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
}
.tl-empty {
  display: flex;
  min-height: 190px;
  align-items: center;
  flex-direction: column;
  justify-content: center;
  gap: 5px;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 12px;
}
.tl-empty p {
  margin: 0;
  color: var(--wbv-text-2, #656c75);
  font-size: 13px;
}
@media (max-width: 980px) {
  .tl-row {
    grid-template-columns: 52px minmax(130px, 1fr) auto;
  }
  .tl-actions {
    grid-column: 2 / -1;
    justify-content: flex-start;
    min-width: 0;
  }
}
</style>
