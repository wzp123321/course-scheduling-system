<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Download } from '@element-plus/icons-vue'
import { getSchedule, saveSchedule } from '@/api/schedule'
import MonthSwitcher from '@/components/MonthSwitcher.vue'
import { useScheduleDraft } from '@/composables/useScheduleDraft'
import { useAuthStore } from '@/stores/auth'
import { useEnumsStore } from '@/stores/enums'
import { useSubjectsStore } from '@/stores/subjects'
import { useAgentContextStore } from '@/stores/agentContext'
import { monthQuery, positiveIdQuery, singleQueryValue, stripGuideQuery } from '@/utils/agent'
import type { ScheduleGridVO, ScheduleSaveReq, ScheduleSaveResultVO } from '@/types/schedule'
import { currentMonth, formatDate, nextMonth, prevMonth } from '@/utils/date'
import DeferredConfirmDialog from './schedule/DeferredConfirmDialog.vue'
import DeferredPool from './schedule/DeferredPool.vue'
import ScheduleExportDialog from './schedule/ScheduleExportDialog.vue'
import ScheduleGrid from './schedule/ScheduleGrid.vue'
import ScheduleResultDialog from './schedule/ScheduleResultDialog.vue'
import StudentPool from './schedule/StudentPool.vue'
import { exportScheduleFiles, exportScheduleTemplate } from './schedule/scheduleExportDownload'
import {
  buildScheduleExportMatrix,
  buildScheduleExportStudents,
  formatScheduleExportTime,
  pickScheduleExportStudents,
  type ScheduleExportFormat,
} from './schedule/scheduleExport'
import { toApiChange, useScheduleBoard } from './schedule/useScheduleBoard'
import { loadScheduleSelection, saveScheduleSelection } from './schedule/scheduleSelection'
import {
  copyPreviousMonthAdditions,
  repeatWeeklyAdditions,
  type ScheduleAddition,
} from './schedule/scheduleBatch'
import { summarizeScheduleBoard } from './schedule/scheduleInfo'
import { sortSlotsByStartTime } from './schedule/scheduleSlotOrder'

/** 排课页壳（frontend-design §4.6.2）：工具栏、banner、三栏布局、加载 / 保存编排 */
const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const subjectsStore = useSubjectsStore()
const enums = useEnumsStore()
const agentContext = useAgentContextStore()
const CONTEXT_OWNER = 'admin-schedule'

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
const exportVisible = ref(false)
const exporting = ref(false)
const templateExporting = ref(false)
const copyingPrevious = ref(false)
const repeatVisible = ref(false)
const repeatForm = ref<{
  studentId: number | null
  slotId: number | null
  startDate: string
  weeks: number
}>({ studentId: null, slotId: null, startDate: '', weeks: 4 })
let loadSeq = 0

const draft = useScheduleDraft()
const board = useScheduleBoard({ draft, grid, subjectId, loading })

const currentSubjectName = computed(() => subjectsStore.enabled.find((s) => s.id === subjectId.value)?.name ?? '')
const canSave = computed(
  () => !!grid.value && grid.value.editable && draft.dirty.value && !loading.value && !saving.value,
)
const conflictCount = computed(() => board.conflictCount.value)
const exportRoster = computed(() =>
  grid.value ? buildScheduleExportStudents(grid.value, board.days.value) : [],
)
const scheduleInfo = computed(() => summarizeScheduleBoard(board.days.value, subjectId.value))

const applyAdditions = (additions: ScheduleAddition[]): number => {
  for (const item of additions) {
    draft.addFromPool(item.studentId, item.date, item.slotId)
  }
  return additions.length
};

const copyPreviousMonth = async (): Promise<void> => {
  if (!grid.value || !subjectId.value || !grid.value.editable || copyingPrevious.value) return
  const targetGrid = grid.value
  const targetSubjectId = subjectId.value
  const targetMonth = month.value
  copyingPrevious.value = true
  try {
    const source = await getSchedule({ subjectId: targetSubjectId, month: prevMonth(targetMonth) })
    if (grid.value !== targetGrid || subjectId.value !== targetSubjectId || month.value !== targetMonth) return
    const additions = copyPreviousMonthAdditions(source, targetGrid, targetSubjectId)
    const added = applyAdditions(additions)
    if (added > 0) {
      ElMessage.success(`已按周内位置生成 ${added} 节新增草稿，请核对后保存`)
    } else {
      ElMessage.info('上月没有可复制的新增课次（已排除顺延、暂停待排、重复课次与不可排日期）')
    }
  } catch {
    // 请求层统一提示，保留当前草稿
  } finally {
    copyingPrevious.value = false
  }
};

const openRepeatDialog = (): void => {
  if (!grid.value || !grid.value.editable) return
  const firstDay = grid.value.days.find((day) => day.editable)?.date ?? grid.value.days[0]?.date ?? ''
  repeatForm.value = {
    studentId: grid.value.students[0]?.id ?? null,
    slotId: grid.value.slots[0]?.id ?? null,
    startDate: firstDay,
    weeks: 4,
  }
  repeatVisible.value = true
};

const isRepeatDateDisabled = (date: Date): boolean => {
  const day = grid.value?.days.find((item) => item.date === formatDate(date))
  return !day?.editable
};

const confirmRepeat = (): void => {
  if (!grid.value) return
  const form = repeatForm.value
  if (form.studentId === null || form.slotId === null || !form.startDate) {
    ElMessage.warning('请选择学生、时段与起始日期')
    return
  }
  const additions = repeatWeeklyAdditions(grid.value, {
    studentId: form.studentId!,
    slotId: form.slotId!,
    startDate: form.startDate,
    weeks: form.weeks,
  }, draft.changes.value)
  const added = applyAdditions(additions)
  if (added === 0) {
    ElMessage.info('所选日期没有可新增的周次（可能超出可排范围或与已有草稿重复）')
    return
  }
  repeatVisible.value = false
  ElMessage.success(`已生成 ${added} 节按周重复草稿，请核对后保存`)
};

const loadGrid = async (): Promise<void> => {
  if (!subjectId.value) {
    grid.value = null
    return
  }
  loading.value = true
  board.clearDrag()
  staleWarning.value = null
  const my = ++loadSeq
  try {
    const g = await getSchedule({ subjectId: subjectId.value, month: month.value })
    if (my !== loadSeq) return
    g.slots = sortSlotsByStartTime(g.slots)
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
};

const refreshGridAfterSave = async (): Promise<void> => {
  if (!subjectId.value) return
  const g = await getSchedule({ subjectId: subjectId.value, month: month.value })
  g.slots = sortSlotsByStartTime(g.slots)
  grid.value = g
  draft.rebase(g)
};

const submitSave = async (): Promise<void> => {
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
};

const handleSave = (): void => {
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
};

const openExportDialog = (): void => {
  if (!grid.value) return
  exportVisible.value = true
};

const handleScheduleExport = async (payload: { studentIds: number[]; format: ScheduleExportFormat }): Promise<void> => {
  if (!grid.value || exporting.value) return
  const students = pickScheduleExportStudents(exportRoster.value, payload.studentIds)
  if (!students.length) {
    ElMessage.warning('请选择要导出的学生')
    return
  }
  exporting.value = true
  try {
    const matrix = buildScheduleExportMatrix(grid.value, board.days.value, payload.studentIds)
    await exportScheduleFiles(
      students,
      matrix,
      {
        month: grid.value.month,
        subjectName: grid.value.subject.name,
        generatedAt: formatScheduleExportTime(),
      },
      payload.format,
    )
    exportVisible.value = false
    if (payload.format === 'xlsx') {
      ElMessage.success(`已导出 ${students.length} 名学生的排课表 Excel`)
    } else {
      ElMessage.success('排课表图片已生成，请查看浏览器下载')
    }
  } catch (error) {
    const message = error instanceof Error && error.message.includes('请改用 Excel') ? error.message : '导出失败，请稍后重试'
    ElMessage.error(message)
  } finally {
    exporting.value = false
  }
};

const handleTemplateExport = async (): Promise<void> => {
  if (!grid.value || templateExporting.value) return
  templateExporting.value = true
  try {
    await exportScheduleTemplate({ month: grid.value.month, slots: grid.value.slots })
    ElMessage.success('排课模板已导出，请查看浏览器下载')
  } catch {
    ElMessage.error('模板导出失败，请稍后重试')
  } finally {
    templateExporting.value = false
  }
};

const discardDraft = async (): Promise<void> => {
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
};

const cancelPlacement = (originLessonId: number): void => {
  const placement = board.placements.value[originLessonId]
  if (!placement) return
  draft.removeVirtual(placement.clientId)
  board.clearDrag()
  ElMessage.success('已取消排入，顺延课仍挂在待补区')
};

const persistSelection = (): void => {
  if (selectionTeacherId <= 0) return
  saveScheduleSelection(selectionTeacherId, { month: month.value, subjectId: subjectId.value })
};

const onSubjectOrMonthChange = (): void => {
  board.clearDrag()
  staleWarning.value = null
  persistSelection()
  void loadGrid()
};

watch([subjectId, month], onSubjectOrMonthChange)

// ------------------------------ 助手：页面上下文登记（§10.6.1） ------------------------------
watch(
  [subjectId, month],
  () => {
    agentContext.setPageContext(CONTEXT_OWNER, {
      routeName: 'admin-schedule',
      subjectId: subjectId.value ?? undefined,
      month: monthQuery(month.value) ?? undefined,
    })
  },
  { immediate: true },
)
onBeforeUnmount(() => agentContext.clearPageContext(CONTEXT_OWNER))

// ------------------------------ 助手：引导 intent（§10.6.2） ------------------------------
let guideFullPath = ''
let guideRunning = false

const clearGuideQuery = async (): Promise<void> => {
  if (route.query.intent === undefined) return
  const rest = stripGuideQuery(route.query as Record<string, unknown>, ['intent', 'subjectId', 'month'])
  await router.replace({ path: route.path, query: rest })
};

const handleGuideIntent = async (): Promise<void> => {
  const intent = singleQueryValue(route.query.intent)
  if (intent !== 'schedule') {
    guideFullPath = ''
    return
  }
  const key = route.fullPath
  if (guideRunning || key === guideFullPath) return
  guideFullPath = key
  guideRunning = true
  try {
    const rawSubject = singleQueryValue(route.query.subjectId)
    const rawMonth = singleQueryValue(route.query.month)
    const targetSubject = rawSubject === null ? null : positiveIdQuery(rawSubject)
    const targetMonth = rawMonth === null ? null : monthQuery(rawMonth)
    if ((rawSubject !== null && targetSubject === null) || (rawMonth !== null && targetMonth === null)) {
      ElMessage.warning('引导已失效，请在原页面重新办理')
      return
    }
    if (targetSubject === null && targetMonth === null) return
    const subjects = await subjectsStore.loadEnabled(true)
    if (targetSubject !== null && !subjects.some((s) => s.id === targetSubject)) {
      ElMessage.warning('引导已失效，请在原页面重新办理')
      return
    }
    const nextSubject = targetSubject ?? subjectId.value
    const nextMonth = targetMonth ?? month.value
    const sameSubject = nextSubject === subjectId.value
    const sameMonth = nextMonth === month.value
    if (sameSubject && sameMonth) return // 目标一致：不重载，不覆盖草稿

    if (draft.dirty.value) {
      let discard = false
      try {
        await ElMessageBox.confirm(
          '当前有未保存的排课草稿。前往助手引导的学科/月份会放弃草稿，是否继续？',
          '有未保存草稿',
          { type: 'warning', confirmButtonText: '放弃草稿并前往', cancelButtonText: '留在当前页' },
        )
        discard = true
      } catch {
        discard = false
      }
      if (!discard) {
        ElMessage.info('草稿未改动，处理后可再次点击助手引导')
        return
      }
      draft.clear()
      board.clearDrag()
      staleWarning.value = null
    }
    if (nextSubject !== null && !sameSubject) subjectId.value = nextSubject
    if (!sameMonth) month.value = nextMonth
  } finally {
    guideRunning = false
    await clearGuideQuery()
  }
};

watch(
  () => route.query,
  () => {
    void handleGuideIntent()
  },
  { immediate: true },
)

onMounted(async () => {
  void enums.ensureLoaded()
  const subjects = await subjectsStore.loadEnabled(true)
  if (!subjects.length) {
    subjectId.value = null
    grid.value = null
    loading.value = false
    return
  }
  // 引导已先设置目标学科时不要被默认/上次选择覆盖
  if (subjectId.value !== null) return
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
      <el-tag
        v-if="grid && !grid.editable"
        type="info"
        effect="light"
        title="可排课月份由系统排课范围配置决定，可编辑日期以服务端返回为准"
      >
        当前月份只读
      </el-tag>
      <el-tag
        v-else-if="grid && grid.editable && grid.editableFromDate"
        type="info"
        effect="light"
        :title="`可编辑范围：${grid.editableFromDate} 至 ${grid.editableToDate}`"
      >
        可编辑至 {{ grid.editableToDate }}
      </el-tag>
      <el-button
        :loading="copyingPrevious"
        :disabled="!grid?.editable || loading"
        @click="copyPreviousMonth"
      >
        复制上月课表
      </el-button>
      <el-button :disabled="!grid?.editable || loading" @click="openRepeatDialog">
        按周重复
      </el-button>
      <span class="push" />
      <el-button v-if="draft.dirty.value" link type="danger" @click="discardDraft">放弃草稿</el-button>
      <el-button :loading="templateExporting" :disabled="!grid" @click="handleTemplateExport">
        <el-icon><Download /></el-icon>
        导出模板
      </el-button>
      <el-button :disabled="!grid" @click="openExportDialog">
        <el-icon><Download /></el-icon>
        导出课表
      </el-button>
      <el-button type="primary" :loading="saving" :disabled="!canSave" @click="handleSave">保存排课</el-button>
    </div>

    <el-alert v-if="staleWarning" type="warning" show-icon :title="staleWarning" @close="staleWarning = null" />
    <el-alert
      v-if="conflictCount > 0"
      type="warning"
      :closable="false"
      :title="`有 ${conflictCount} 项变更保存时冲突，已在对应格子标红`"
    />
    <div v-if="grid" class="sched-info">
      <span>当前课表 {{ scheduleInfo.total }} 节（草稿 {{ scheduleInfo.draft }} 节）</span>
      <span>顺延补课 {{ scheduleInfo.makeup }} 节</span>
      <span>其他学科占用 {{ scheduleInfo.otherSubject }} 节</span>
      <span>可编辑 {{ scheduleInfo.editableDays }} 天</span>
      <span>顺延待补 {{ grid.deferredTotal ?? grid.deferred.length }} 节</span>
      <span>学生 {{ grid.students.length }} 人</span>
    </div>
    <div v-if="board.pickTip.value" class="sched-pick-hint">
      <span>{{ board.pickTip.value }}</span>
      <el-button link type="primary" @click="board.clearDrag">取消选择</el-button>
    </div>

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
      <div class="empty-line">
        加载失败，请稍后重试
        <el-button link type="primary" @click="loadGrid">重试</el-button>
      </div>
    </div>
    <div v-else class="sched-wrap">
      <div class="sched-side">
        <StudentPool
          :students="grid?.students ?? []"
          :picked-key="board.pickedKey.value"
          @student-pick="board.onStudentPick"
          @student-drag-start="board.onStudentDragStart"
          @drag-end="board.onDragEnd"
          @cancel-drop="board.onCancelZoneDrop"
        />
        <DeferredPool
          :cards="grid?.deferred ?? []"
          :current-subject-id="subjectId ?? 0"
          :placements="board.placements.value"
          :dragging="board.dragging.value"
          :picked-key="board.pickedKey.value"
          @deferred-pick="board.onDeferredPick"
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
          :picked-key="board.pickedKey.value"
          @cell-drag-over="board.onCellDragOver"
          @cell-drag-leave="board.onCellDragLeave"
          @cell-drop="board.onCellDrop"
          @chip-drag-start="board.onChipDragStart"
          @chip-drag-end="board.onDragEnd"
          @chip-remove="board.onRemoveChip"
          @chip-pick="board.onChipPick"
          @cell-click="board.onCellClick"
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
    <ScheduleExportDialog
      v-model="exportVisible"
      :students="exportRoster"
      :month="grid?.month ?? month"
      :subject-name="grid?.subject.name ?? currentSubjectName"
      :loading="exporting"
      @export="handleScheduleExport"
    />
    <el-dialog v-model="repeatVisible" title="按周重复排课" width="560px" append-to-body>
      <el-form label-width="84px">
        <el-form-item label="学生">
          <el-select v-model="repeatForm.studentId" filterable placeholder="选择学生" style="width: 100%">
            <el-option
              v-for="student in grid?.students ?? []"
              :key="student.id"
              :label="student.name"
              :value="student.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="时段">
          <el-select v-model="repeatForm.slotId" placeholder="选择时段" style="width: 100%">
            <el-option
              v-for="slot in grid?.slots ?? []"
              :key="slot.id"
              :label="`${slot.name} ${slot.startTime.slice(0, 5)}-${slot.endTime.slice(0, 5)}`"
              :value="slot.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="起始日期">
          <el-date-picker
            v-model="repeatForm.startDate"
            type="date"
            value-format="YYYY-MM-DD"
            :clearable="false"
            :disabled-date="isRepeatDateDisabled"
            placeholder="选择起始日期"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="重复周数">
          <el-input-number v-model="repeatForm.weeks" :min="1" :max="12" />
          <span class="repeat-hint">跨月或超范围周次自动跳过</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="repeatVisible = false">取消</el-button>
        <el-button type="primary" @click="confirmRepeat">加入草稿</el-button>
      </template>
    </el-dialog>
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
.repeat-hint {
  margin-left: 10px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.sched-info {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  padding: 6px 2px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.sched-pick-hint {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 4px 10px;
  border: 1px solid var(--el-color-primary-light-7);
  border-radius: var(--el-border-radius-base);
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 12px;
}
</style>
