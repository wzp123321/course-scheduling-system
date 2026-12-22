<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getSchedule, saveSchedule } from '@/api/schedule'
import MonthSwitcher from '@/components/MonthSwitcher.vue'
import { useScheduleDraft } from '@/composables/useScheduleDraft'
import { useAuthStore } from '@/stores/auth'
import { useEnumsStore } from '@/stores/enums'
import { useSubjectsStore } from '@/stores/subjects'
import type { ScheduleGridVO, ScheduleSaveReq, ScheduleSaveResultVO } from '@/types/schedule'
import { currentMonth, nextMonth } from '@/utils/date'
import DeferredConfirmDialog from './schedule/DeferredConfirmDialog.vue'
import DeferredPool from './schedule/DeferredPool.vue'
import ScheduleGrid from './schedule/ScheduleGrid.vue'
import ScheduleResultDialog from './schedule/ScheduleResultDialog.vue'
import StudentPool from './schedule/StudentPool.vue'
import { toApiChange, useScheduleBoard } from './schedule/useScheduleBoard'
import { loadScheduleSelection, saveScheduleSelection } from './schedule/scheduleSelection'

/** 排课页壳（frontend-design §4.6.2）：工具栏、banner、三栏布局、加载 / 保存编排 */
const router = useRouter()
const auth = useAuthStore()
const subjectsStore = useSubjectsStore()
const enums = useEnumsStore()

const selectionTeacherId = auth.teacher?.id ?? 0
const storedSelection = selectionTeacherId > 0 ? loadScheduleSelection(selectionTeacherId) : null
const subjectId = ref<number | null>(null)
const month = ref<string>(storedSelection?.month ?? nextMonth(currentMonth()))
const grid = ref<ScheduleGridVO | null>(null)
const loading = ref(false)
const saving = ref(false)
const staleWarning = ref<string | null>(null)
const deferredDialogVisible = ref(false)
const resultVisible = ref(false)
const saveResult = ref<ScheduleSaveResultVO | null>(null)
let loadSeq = 0

const draft = useScheduleDraft()
const board = useScheduleBoard({ draft, grid, subjectId, loading })

const currentSubjectName = computed(() => subjectsStore.enabled.find((s) => s.id === subjectId.value)?.name ?? '')
const canSave = computed(
  () => !!grid.value && grid.value.editable && draft.dirty.value && !loading.value && !saving.value,
)
const conflictCount = computed(() => board.conflictCount.value)

async function loadGrid(): Promise<void> {
  if (!subjectId.value) {
    grid.value = null
    return
  }
  loading.value = true
  staleWarning.value = null
  const my = ++loadSeq
  try {
    const g = await getSchedule({ subjectId: subjectId.value, month: month.value })
    if (my !== loadSeq) return
    grid.value = g
    const restored = draft.init(g, {
      teacherId: auth.teacher?.id ?? 0,
      month: month.value,
      subjectId: subjectId.value,
    })
    if (restored.restored) ElMessage.info(`已恢复未保存草稿（${restored.restoredCount} 项变更）`)
    if (restored.warning) staleWarning.value = restored.warning
  } catch {
    // 请求层已统一提示；保留空态 / 上次数据
  } finally {
    if (my === loadSeq) loading.value = false
  }
}

async function refreshGridAfterSave(): Promise<void> {
  if (!subjectId.value) return
  const g = await getSchedule({ subjectId: subjectId.value, month: month.value })
  grid.value = g
  draft.rebase(g)
}

async function submitSave(): Promise<void> {
  if (!subjectId.value || !grid.value) return
  saving.value = true
  try {
    const payload: ScheduleSaveReq = {
      subjectId: subjectId.value,
      month: month.value,
      changes: draft.changes.value.map(toApiChange),
    }
    const res = await saveSchedule(payload)
    draft.applySaveResult(res)
    saveResult.value = res
    deferredDialogVisible.value = false
    if (res.conflicts.length > 0) {
      ElMessage.warning(`已保存 ${res.saved.length} 项，${res.conflicts.length} 项冲突未保存，请修正后重新保存`)
    } else if (res.saved.length > 0) {
      ElMessage.success('保存成功，收费单已同步更新')
    }
    const skipped = res.bills.filter((b) => b.action === 'SKIPPED_PAID')
    if (skipped.length) {
      ElMessage.warning(
        `${skipped.map((b) => b.studentName).join('、')} 当月收费单已收，新加课次保持未计费，将并入下一张收费单「往月补计」`,
      )
    }
    resultVisible.value = true
    await refreshGridAfterSave()
  } catch {
    // 整单错误（42203 / 40401 / 42201 等）由请求层提示，草稿与弹窗状态不变
  } finally {
    saving.value = false
  }
}

function handleSave(): void {
  if (saving.value) return
  if (!grid.value || !grid.value.editable) {
    ElMessage.warning('当前月份只读，不可保存')
    return
  }
  if (!draft.dirty.value) {
    ElMessage.info('没有需要保存的改动')
    return
  }
  if (grid.value.deferred.length > 0) {
    deferredDialogVisible.value = true
    return
  }
  void submitSave()
}

async function discardDraft(): Promise<void> {
  try {
    await ElMessageBox.confirm('确定放弃当前未保存的排课改动吗？', '放弃草稿', {
      type: 'warning',
      confirmButtonText: '放弃',
      cancelButtonText: '取消',
    })
    draft.clear()
    board.clearDrag()
    staleWarning.value = null
  } catch {
    // 用户取消
  }
}

function cancelPlacement(originLessonId: number): void {
  const placement = board.placements.value[originLessonId]
  if (!placement) return
  draft.removeVirtual(placement.clientId)
  board.clearDrag()
  ElMessage.success('已取消排入，顺延课仍挂在待补区')
}

function persistSelection(): void {
  if (selectionTeacherId <= 0) return
  saveScheduleSelection(selectionTeacherId, { month: month.value, subjectId: subjectId.value })
}

function onSubjectOrMonthChange(): void {
  board.clearDrag()
  staleWarning.value = null
  persistSelection()
  void loadGrid()
}

watch([subjectId, month], onSubjectOrMonthChange)

onMounted(async () => {
  void enums.ensureLoaded()
  const subjects = await subjectsStore.loadEnabled(true)
  if (!subjects.length) {
    subjectId.value = null
    grid.value = null
    loading.value = false
    return
  }
  const restoredSubject = storedSelection?.subjectId
  const matched = restoredSubject !== undefined ? subjects.find((s) => s.id === restoredSubject) : undefined
  subjectId.value = matched?.id ?? subjects[0].id
})
</script>

<template>
  <div class="schedule-page" @dragover.prevent @drop="board.onCancelZoneDrop()">
    <div class="sched-bar">
      <el-select v-model="subjectId" style="width: 110px" placeholder="学科">
        <el-option v-for="s in subjectsStore.enabled" :key="s.id" :label="s.name" :value="s.id" />
      </el-select>
      <MonthSwitcher v-model="month" />
      <el-tag v-if="draft.dirty.value" type="warning" effect="light">
        有未保存的改动 · {{ draft.changes.value.length }} 项
      </el-tag>
      <span class="muted" style="font-size: 12px">
        按「{{ currentSubjectName }}」排整月 · 一格一人 · 冲突按当前时段模板起止时间计算
      </span>
      <span class="push" />
      <el-button v-if="draft.dirty.value" link type="danger" @click="discardDraft">放弃草稿</el-button>
      <el-button type="primary" :loading="saving" :disabled="!canSave" @click="handleSave">保存排课</el-button>
    </div>

    <el-alert v-if="staleWarning" type="warning" show-icon :title="staleWarning" @close="staleWarning = null" />
    <el-alert
      v-if="grid && !grid.editable"
      type="info"
      :closable="false"
      title="当前月份只读：仅当月（今天及之后）与下月可排课"
    />
    <el-alert
      v-if="grid && grid.editable && grid.editableFromDate"
      type="info"
      :closable="false"
      :title="`可编辑范围：${grid.editableFromDate} 至 ${grid.editableToDate}（当月仅今天及之后可编辑）`"
    />
    <el-alert
      v-if="conflictCount > 0"
      type="warning"
      :closable="false"
      :title="`有 ${conflictCount} 项变更保存时冲突未生效，已在对应格子标红；请调整后重新保存`"
    />

    <div v-if="!subjectId" class="panel">
      <div class="empty-line">暂无启用学科，无法排课</div>
    </div>
    <div v-else-if="grid && grid.slots.length === 0" class="panel">
      <div class="empty-line">
        尚未配置时段模板，无法排课
        <el-button link type="primary" @click="router.push('/admin/slots')">去配置时段模板</el-button>
      </div>
    </div>
    <div v-else-if="!grid && !loading" class="panel">
      <div class="empty-line">加载失败，点击重试</div>
      <div style="text-align: center; padding-bottom: 16px">
        <el-button @click="loadGrid">重试</el-button>
      </div>
    </div>
    <div v-else class="sched-wrap">
      <div class="sched-side">
        <StudentPool
          :students="grid?.students ?? []"
          @student-drag-start="board.onStudentDragStart"
          @drag-end="board.onDragEnd"
          @cancel-drop="board.onCancelZoneDrop"
        />
        <DeferredPool
          :cards="grid?.deferred ?? []"
          :current-subject-id="subjectId ?? 0"
          :placements="board.placements.value"
          :dragging="board.dragging.value"
          @deferred-drag-start="board.onDeferredDragStart"
          @drag-end="board.onDragEnd"
          @cancel-drop="board.onCancelZoneDrop"
          @cancel-placement="cancelPlacement"
        />
      </div>
      <div class="grid-wrap" v-loading="loading">
        <ScheduleGrid
          :days="board.days.value"
          :slots="grid?.slots ?? []"
          :dragging="board.dragging.value"
          :drag-over-key="board.dragOverKey.value"
          :editable="grid?.editable ?? false"
          :current-subject-id="subjectId ?? 0"
          @cell-drag-over="board.onCellDragOver"
          @cell-drag-leave="board.onCellDragLeave"
          @cell-drop="board.onCellDrop"
          @chip-drag-start="board.onChipDragStart"
          @chip-drag-end="board.onDragEnd"
          @chip-remove="board.onRemoveChip"
        />
      </div>
    </div>

    <DeferredConfirmDialog
      v-model="deferredDialogVisible"
      :cards="grid?.deferred ?? []"
      :placements="board.placements.value"
      :loading="saving"
      @confirm="submitSave"
    />
    <ScheduleResultDialog v-model="resultVisible" :result="saveResult" />
  </div>
</template>

<style scoped>
.schedule-page {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.schedule-page :deep(.sched-wrap) {
  flex: 1;
  min-height: 0;
  align-items: stretch;
}
.schedule-page :deep(.sched-side) {
  overflow-y: auto;
}
.schedule-page :deep(.grid-wrap) {
  max-height: none;
  height: 100%;
}
</style>
