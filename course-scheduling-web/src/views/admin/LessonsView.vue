<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, Download } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { cleanParams } from '@/api/request'
import { correctLesson, correctLessonActual, getLesson, listLessons } from '@/api/lesson'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import StatusTag from '@/components/StatusTag.vue'
import StudentSelect from '@/components/StudentSelect.vue'
import { exportLessons } from './exports/adminExport'
import LegacyPendingDrawer from './lessons/LegacyPendingDrawer.vue'
import DeferredPendingDrawer from './lessons/DeferredPendingDrawer.vue'
import LessonDetailDrawer from './lessons/LessonDetailDrawer.vue'
import CorrectLessonDialog from '@/components/lesson/CorrectLessonDialog.vue'
import LessonNoteDialog from '@/components/lesson/LessonNoteDialog.vue'
import { usePagination } from '@/composables/usePagination'
import { useEnumsStore } from '@/stores/enums'
import { useDictsStore } from '@/stores/dicts'
import { useSubjectsStore } from '@/stores/subjects'
import { useAgentContextStore } from '@/stores/agentContext'
import type { OpConfirmPayload } from '@/types/common'
import type { LessonActionVO, LessonDetailVO, LessonListItemVO, LessonListQuery } from '@/types/lesson'
import { currentMonth } from '@/utils/date'
import { monthQuery, positiveIdQuery, singleQueryValue, stripGuideQuery } from '@/utils/agent'
import {
  correctHint,
  correctSuccessText,
  correctionOptions,
  correctionTargetStatus,
  isLessonCorrectionAct,
  lessonBillingText,
  lessonDurationText,
} from './lessons/lessonActions'
import type { LessonCorrectionAct } from './lessons/lessonActions'

/**
 * 课次管理（frontend-design §4.7.1 / 契约 §7）：
 * 筛选（月份 / 学生 / 学科 / 状态含派生 / 含留痕）+ 列表 + 顺延待排虚拟行置顶 + 详情抽屉
 * + 纠错（COMPLETED·PARTIAL ↔ LEAVE，基于 OpConfirmDialog）+ 课后记录补录 / 修改。
 * 管理后台不提供待上课次的完成 / 部分上课 / 请假入口（仅工作台）。
 */
const enums = useEnumsStore()
const dicts = useDictsStore()
const reasonType = ref('')
const reasonDetail = ref('')
const reasonOptions = computed(() => dicts.options('attendance_reason'))
const subjectsStore = useSubjectsStore()
const route = useRoute()
const router = useRouter()
const agentContext = useAgentContextStore()
const CONTEXT_OWNER = 'admin-lessons'

type LessonRow = LessonListItemVO & { __virtual?: boolean }

const query = reactive({
  month: currentMonth() as string,
  studentId: null as number | null,
  subjectId: null as number | null,
  status: '' as string,
  includeDead: false,
})

const statusOptions = computed(() => enums.options('lessonStatus', { includeDerived: true }))
const subjectOptions = computed(() => subjectsStore.all.map((s) => ({ label: s.name, value: s.id })))

const { page, size, total, list, loading, search, onSizeChange, onPageChange } = usePagination<LessonListItemVO>((p) =>
  listLessons(
    cleanParams({
      month: query.month || undefined,
      studentId: query.studentId ?? undefined,
      subjectId: query.subjectId ?? undefined,
      status: (query.status || undefined) as LessonListQuery['status'],
      includeDead: query.includeDead || undefined,
      page: p.page,
      size: p.size,
    }),
  ),
)

/* ------------------------------ 顺延待排虚拟行 ------------------------------ */

const deferredRows = ref<LessonListItemVO[]>([])
const deferredTotal = ref(0)

const loadDeferredRows = async (): Promise<void> => {
  // 指定状态时不再单独加载（避免与状态筛选结果重复）
  if (query.status !== '') {
    deferredRows.value = []
    deferredTotal.value = 0
    return
  }
  try {
    const res = await listLessons({ status: 'DEFERRED_PENDING', page: 1, size: 100 })
    deferredRows.value = Array.isArray(res?.list) ? res.list : []
    deferredTotal.value = typeof res?.total === 'number' ? res.total : deferredRows.value.length
  } catch {
    deferredRows.value = []
    deferredTotal.value = 0
  }
};

/** 刷新全部：主列表 + 顺延待排虚拟行 */
const refreshAll = async (): Promise<void> => {
  await Promise.all([loadDeferredRows(), search()])
};

/** 当前页展示行：仅未指定状态且第 1 页时把顺延待排置顶 */
const rows = computed<LessonRow[]>(() => {
  const base: LessonRow[] = list.value
  if (query.status === '' && page.value === 1 && deferredRows.value.length > 0) {
    const virtual: LessonRow[] = deferredRows.value.map((row) => ({ ...row, __virtual: true }))
    return [...virtual, ...base]
  }
  return base
})

const onFilterChange = (): void => {
  void refreshAll()
};

const resetFilters = (): void => {
  query.month = currentMonth()
  query.studentId = null
  query.subjectId = null
  query.status = ''
  query.includeDead = false
  void refreshAll()
};

const exporting = ref(false)
const onExport = async (): Promise<void> => {
  exporting.value = true
  try {
    const count = await exportLessons(query)
    ElMessage.success(`已导出 ${count} 条课次`)
  } catch {
    // 错误提示由请求层统一弹出
  } finally {
    exporting.value = false
  }
};

/* ------------------------------ 弹窗 / 抽屉状态 ------------------------------ */

const drawerState = reactive<{ visible: boolean; lessonId: number | null }>({
  visible: false,
  lessonId: null,
})
const legacyVisible = ref(false)
const deferredVisible = ref(false)
const drawerRef = ref<InstanceType<typeof LessonDetailDrawer> | null>(null)

/** 改判请假 / 已完成：本页 OpConfirmDialog */
const correctState = reactive<{
  visible: boolean
  lesson: LessonListItemVO | null
  act: 'leave' | 'completed' | null
  loading: boolean
}>({
  visible: false,
  lesson: null,
  act: null,
  loading: false,
})

/** 改判部分上课：独立弹窗 */
const partialState = reactive<{ visible: boolean; lesson: LessonListItemVO | null }>({
  visible: false,
  lesson: null,
})

/** 课后记录补录 / 修改 */
const noteState = reactive<{ visible: boolean; lessonId: number | null }>({
  visible: false,
  lessonId: null,
})

const openDetail = (row: LessonRow): void => {
  drawerState.lessonId = row.id
  drawerState.visible = true
};

const onRowCommand = (row: LessonRow, command: unknown): void => {
  if (!isLessonCorrectionAct(command)) return
  const act: LessonCorrectionAct = command
  if (act === 'partial') {
    partialState.lesson = row
    partialState.visible = true
    return
  }
  correctState.lesson = row
  correctState.act = act
  correctState.visible = true
  reasonType.value = ''
  reasonDetail.value = ''
  if (act === 'leave') void dicts.ensureLoaded()
};

/** 刷新列表 + 若抽屉打开且为同一课次则刷新详情 */
const refreshWithDrawer = (lessonId: number): void => {
  void refreshAll()
  if (drawerState.visible && drawerState.lessonId === lessonId) {
    void drawerRef.value?.reload()
  }
};

const onConfirmCorrect = async (payload: OpConfirmPayload): Promise<void> => {
  const lesson = correctState.lesson
  const act = correctState.act
  if (!lesson || !act || correctState.loading) return
  const targetStatus = correctionTargetStatus(act)
  if (!targetStatus) return
  let reason: { reasonType?: string; reasonDetail?: string } = {}
  if (act === 'leave') {
    const detail = reasonDetail.value.trim()
    if (!reasonType.value) {
      ElMessage.warning('请选择请假原因')
      return
    }
    if (!detail) {
      ElMessage.warning('请填写原因说明')
      return
    }
    reason = { reasonType: reasonType.value, reasonDetail: detail }
  }
  correctState.loading = true
  try {
    const request = lesson.status === 'PARTIAL' ? correctLessonActual : correctLesson
    await request(lesson.id, {
      targetStatus,
      ...reason,
      remark: payload.remark,
      attachmentIds: payload.attachmentIds,
    })
    ElMessage.success(correctSuccessText(act, lesson.studentName, lesson.status))
    correctState.visible = false
    refreshWithDrawer(lesson.id)
  } catch {
    // 42207/42208/42209/42210 由请求层提示，弹窗保持打开
  } finally {
    correctState.loading = false
  }
};

const onPartialSuccess = (action: LessonActionVO): void => {
  const id = action.lesson?.id
  if (id !== undefined) refreshWithDrawer(id)
};

const onNoteSaved = (): void => {
  const id = noteState.lessonId
  if (id !== null && id !== undefined) refreshWithDrawer(id)
};

const onDrawerEditNote = (detail: LessonDetailVO): void => {
  noteState.lessonId = detail.id
  noteState.visible = true
};

const onLegacyChanged = (): void => {
  void refreshAll()
};

const openNote = (row: LessonRow): void => {
  noteState.lessonId = row.id
  noteState.visible = true
};

onMounted(() => {
  void enums.ensureLoaded()
  void dicts.ensureLoaded()
  void subjectsStore.loadAll()
  void refreshAll()
})

const canAddNote = (row: LessonRow): boolean => {
  return !row.__virtual && (row.status === 'COMPLETED' || row.status === 'PARTIAL')
};

// ------------------------------ 助手：页面上下文登记（§10.6.1） ------------------------------
watch(
  [
    () => drawerState.visible,
    () => drawerState.lessonId,
    () => correctState.visible,
    () => correctState.lesson?.id,
    () => partialState.visible,
    () => partialState.lesson?.id,
    () => noteState.visible,
    () => noteState.lessonId,
    () => query.month,
    () => query.studentId,
    () => query.subjectId,
  ],
  () => {
    let lessonId: number | null = null
    if (drawerState.visible) lessonId = drawerState.lessonId
    else if (correctState.visible) lessonId = correctState.lesson?.id ?? null
    else if (partialState.visible) lessonId = partialState.lesson?.id ?? null
    else if (noteState.visible) lessonId = noteState.lessonId
    agentContext.setPageContext(CONTEXT_OWNER, {
      routeName: 'admin-lessons',
      month: monthQuery(query.month) ?? undefined,
      studentId: query.studentId ?? undefined,
      subjectId: query.subjectId ?? undefined,
      lessonId: lessonId ?? undefined,
    })
  },
  { immediate: true },
)
onBeforeUnmount(() => agentContext.clearPageContext(CONTEXT_OWNER))

// ------------------------------ 助手：引导 intent（§10.6.2） ------------------------------
const GUIDE_INVALID = '引导已失效，请在原页面重新办理'
let guideFullPath = ''
let guideRunning = false

const clearGuideQuery = async (): Promise<void> => {
  if (route.query.intent === undefined) return
  const rest = stripGuideQuery(route.query as Record<string, unknown>, ['intent', 'lessonId'])
  await router.replace({ path: route.path, query: rest })
};

const handleGuideIntent = async (): Promise<void> => {
  const intent = singleQueryValue(route.query.intent)
  if (!intent) {
    guideFullPath = ''
    return
  }
  if (intent !== 'correct' && intent !== 'note') return
  const key = route.fullPath
  if (guideRunning || key === guideFullPath) return
  guideFullPath = key
  guideRunning = true
  try {
    const lessonId = positiveIdQuery(singleQueryValue(route.query.lessonId))
    if (lessonId === null) {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    let detail: LessonDetailVO
    try {
      detail = await getLesson(lessonId)
    } catch {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    if (intent === 'note') {
      if (detail.status !== 'COMPLETED' && detail.status !== 'PARTIAL') {
        ElMessage.warning(GUIDE_INVALID)
        return
      }
      noteState.lessonId = detail.id
      noteState.visible = true
      return
    }
    // intent === 'correct'：只有唯一合法目标时才打开对应原弹窗，否则只开详情（不猜目标状态）
    const options = correctionOptions(detail)
    if (options.length === 0) {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    if (options.length > 1) {
      openDetail(detail)
      return
    }
    onRowCommand(detail, options[0].act)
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

watch(
  () => route.query.open,
  (open) => {
    if (open === 'legacy') legacyVisible.value = true
    if (open === 'deferred') deferredVisible.value = true
  },
  { immediate: true },
)
</script>

<template>
  <div class="panel panel-fill">
    <div class="panel-head br">
      <div class="filters">
        <el-date-picker
          v-model="query.month"
          type="month"
          value-format="YYYY-MM"
          placeholder="全部月份"
          clearable
          style="width: 140px"
          @change="onFilterChange"
        />
        <StudentSelect v-model="query.studentId" style="width: 160px" @change="onFilterChange" />
        <el-select
          v-model="query.subjectId"
          placeholder="全部学科"
          clearable
          style="width: 120px"
          @change="onFilterChange"
        >
          <el-option v-for="opt in subjectOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
        <el-select
          v-model="query.status"
          placeholder="全部状态"
          clearable
          style="width: 134px"
          @change="onFilterChange"
        >
          <el-option v-for="opt in statusOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
        <el-checkbox
          v-model="query.includeDead"
          title="包含调课、请假、顺延已补、已作废的留痕记录"
          @change="onFilterChange"
        >
          含留痕记录
        </el-checkbox>
        <el-button @click="resetFilters">重置</el-button>
        <el-button :icon="Download" :loading="exporting" @click="onExport">导出</el-button>
        <el-button type="warning" plain @click="legacyVisible = true">历史遗留待上课</el-button>
      </div>
    </div>

    <div class="table-scroll">
      <el-table :data="rows" v-loading="loading" row-key="id" empty-text="暂无课次" height="100%">
      <el-table-column type="index" label="序号" width="60" align="center" />
      <el-table-column label="日期" width="120">
        <template #default="{ row }">
          <div class="num">{{ row.lessonDate ?? '—' }}</div>
          <el-tag v-if="row.isMakeup" type="warning" effect="light">顺延</el-tag>
          <div v-if="row.__virtual" class="cell-sub">无日期 · 原 {{ row.originLessonDate ?? '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="时段" width="140">
        <template #default="{ row }">
          <div class="num">{{ row.slotName }}</div>
          <div class="cell-sub num">{{ row.slotStart }}-{{ row.slotEnd }}</div>
        </template>
      </el-table-column>
      <el-table-column label="学生" width="90">
        <template #default="{ row }"><span class="cell-strong">{{ row.studentName }}</span></template>
      </el-table-column>
      <el-table-column label="学科" width="70">
        <template #default="{ row }">{{ row.subjectName }}</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <StatusTag kind="lesson" :code="row.status" :label="row.statusLabel" :paused="row.pausedPending" />
        </template>
      </el-table-column>
      <el-table-column label="时长" min-width="160">
        <template #default="{ row }">
          <span :class="row.status === 'PARTIAL' ? 'num warn-text' : 'num'">{{ lessonDurationText(row) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="计费归属" min-width="150">
        <template #default="{ row }">
          <span :class="row.billId ? 'num' : 'muted'">{{ lessonBillingText(row) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="课后记录" width="110">
        <template #default="{ row }">
          <span class="muted">{{ row.hasNote ? '已有记录' : '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="196" fixed="right">
        <template #default="{ row }">
          <div class="op-links">
            <el-button link type="primary" class="link-btn" @click="openDetail(row)">详情</el-button>
            <template v-if="correctionOptions(row).length > 0">
              <span class="op-divider">|</span>
              <el-dropdown trigger="click" @command="onRowCommand(row, $event)">
                <el-button link type="primary" class="link-btn">
                  修正<el-icon class="more-icon"><ArrowDown /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      v-for="item in correctionOptions(row)"
                      :key="item.act"
                      :command="item.act"
                    >
                      {{ item.label }}
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </template>
            <template v-if="canAddNote(row)">
              <span class="op-divider">|</span>
              <el-button
                link
                type="primary"
                class="link-btn"
                @click="openNote(row)"
              >
                {{ row.hasNote ? '改记录' : '补录' }}
              </el-button>
            </template>
          </div>
        </template>
      </el-table-column>
      </el-table>
    </div>

    <div class="panel-foot" :class="deferredTotal > 0 ? 'between' : ''">
      <el-button v-if="deferredTotal > 0" link type="primary" class="deferred-hint" @click="deferredVisible = true">
        另有顺延待排 {{ deferredTotal }} 条，管理顺延待补
      </el-button>
      <el-pagination
        background
        layout="total, sizes, prev, pager, next"
        :total="total"
        :page-sizes="[10, 20, 50]"
        v-model:current-page="page"
        v-model:page-size="size"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </div>
  </div>

  <!-- 课次详情抽屉 -->
  <LessonDetailDrawer
    ref="drawerRef"
    v-model="drawerState.visible"
    :lesson-id="drawerState.lessonId"
    @edit-note="onDrawerEditNote"
  />

  <!-- 历史遗留待上课补录 -->
  <LegacyPendingDrawer v-model="legacyVisible" @changed="onLegacyChanged" />
  <DeferredPendingDrawer v-model="deferredVisible" />

  <!-- 改判请假 / 已完成（备注 + 图片） -->
  <OpConfirmDialog
    v-if="correctState.lesson && correctState.act"
    v-model="correctState.visible"
    :title="correctState.act === 'leave' ? '改判为「请假」' : '改判为「已完成」'"
    :hint="correctHint(correctState.act, correctState.lesson)"
    ok-text="确认改判"
    :danger="correctState.act === 'leave'"
    :loading="correctState.loading"
    @confirm="onConfirmCorrect"
  >
    <template v-if="correctState.act === 'leave'">
      <el-form-item label="请假原因类目（必填）">
        <el-select v-model="reasonType" placeholder="请选择原因类目" style="width: 100%">
          <el-option v-for="opt in reasonOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="原因说明（必填）">
        <el-input v-model="reasonDetail" type="textarea" :rows="3" :maxlength="500" show-word-limit placeholder="请具体说明原因" />
      </el-form-item>
    </template>
  </OpConfirmDialog>

  <!-- 改判部分上课 -->
  <CorrectLessonDialog
    v-if="partialState.lesson"
    v-model="partialState.visible"
    :lesson="partialState.lesson"
    @success="onPartialSuccess"
  />

  <!-- 课后记录补录 / 修改 -->
  <LessonNoteDialog
    :model-value="noteState.visible"
    :lesson-id="noteState.lessonId"
    @update:model-value="noteState.visible = $event"
    @saved="onNoteSaved"
  />
</template>

<style scoped>
.more-icon {
  margin-left: 2px;
  font-size: var(--el-font-size-extra-small);
}
.warn-text {
  color: var(--el-color-warning-dark-2);
}
.deferred-hint {
  font-size: 12.5px;
}
</style>
