<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { getWorkbenchAttendance } from '@/api/workbench'
import { cleanParams } from '@/api/request'
import StudentSelect from '@/components/StudentSelect.vue'
import AttendanceDetail from './AttendanceDetail.vue'
import type {
  AttendanceLessonVO,
  AttendanceMonthVO,
  AttendanceSlotVO,
} from '@/types/workbench'
import { formatMinutes } from '@/utils/duration'

interface CellGroup {
  live: AttendanceLessonVO[]
  trails: AttendanceLessonVO[]
}

interface HoverState {
  item: AttendanceLessonVO
  left: number
  top: number
}

/** 工作台月度明细传入已选月份；不传时保持原行为（服务端当月）。 */
const props = withDefaults(
  defineProps<{
    initialMonth?: string
  }>(),
  { initialMonth: '' },
)

const month = ref(props.initialMonth)
const studentId = ref<number | null>(null)
const data = ref<AttendanceMonthVO | null>(null)
const loading = ref(false)
const error = ref(false)
const loaded = ref(false)
const locatedLessonId = ref<number | null>(null)
const returnMonth = ref<string | null>(null)
const historyExpanded = ref(false)
let seq = 0

const monthText = computed(() => data.value?.month ?? month.value)
const singleStudent = computed(() => studentId.value !== null)
const days = computed(() => {
  if (!data.value) return []
  const [y, m] = data.value.month.split('-').map(Number)
  if (!y || !m) return []
  const count = new Date(y, m, 0).getDate()
  return Array.from({ length: count }, (_, i) => {
    const date = `${data.value!.month}-${String(i + 1).padStart(2, '0')}`
    const weekday = new Date(y, m - 1, i + 1).getDay()
    return {
      date,
      label: `${m}/${i + 1}`,
      weekdayLabel: ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][weekday],
      weekday,
      isToday: data.value!.today === date,
      isWeekend: weekday === 0 || weekday === 6,
    }
  })
})
const isTrail = (item: AttendanceLessonVO): boolean => item.lesson.status === 'RESCHEDULED' || item.lesson.status === 'CANCELLED'
const normTime = (value: string | null | undefined): string => (value ?? '').slice(0, 5)
function slotKey(slot: { slotName: string; slotStart: string; slotEnd: string }): string {
  return `${slot.slotName ?? ''}|${normTime(slot.slotStart)}|${normTime(slot.slotEnd)}`
}
const cells = computed(() => {
  const map = new Map<string, CellGroup>()
  for (const item of data.value?.lessons ?? []) {
    const l = item.lesson
    if (!l.lessonDate) continue
    const key = `${l.lessonDate}|${slotKey(l)}`
    let group = map.get(key)
    if (!group) {
      group = { live: [], trails: [] }
      map.set(key, group)
    }
    if (isTrail(item)) group.trails.push(item)
    else group.live.push(item)
  }
  return map
})
function cellItems(date: string, slot: AttendanceSlotVO): AttendanceLessonVO[] {
  const group = cells.value.get(`${date}|${slotKey(slot)}`)
  if (!group) return []
  return group.live.length ? group.live : group.trails
}
/** 同格被隐藏的留痕课次，进详情展示 */
function cellTrails(date: string, slot: AttendanceSlotVO, item: AttendanceLessonVO): AttendanceLessonVO[] {
  const group = cells.value.get(`${date}|${slotKey(slot)}`)
  if (!group || !group.live.includes(item)) return []
  return group.trails
}
function statusText(item: AttendanceLessonVO): string {
  const l = item.lesson
  if (l.status === 'PENDING') return l.pausedPending ? '暂停待排' : '待上'
  if (l.status === 'COMPLETED') return '已上'
  if (l.status === 'PARTIAL') return `部分 ${l.actualMinutes ?? 0}/${l.plannedMinutes}`
  if (l.status === 'LEAVE') return '请假'
  if (l.status === 'RESCHEDULED') return '已调课'
  if (l.status === 'CANCELLED') return '已取消'
  return l.statusLabel || l.status
}
function needsReason(item: AttendanceLessonVO): boolean {
  return item.lesson.status === 'LEAVE' || (item.lesson.status === 'PENDING' && item.lesson.pausedPending)
}
function reasonShort(item: AttendanceLessonVO): string {
  const r = item.reason
  if (r.state === 'STRUCTURED') return `${r.typeLabel || r.type || ''} · ${r.detail || ''}`
  if (r.state === 'LEGACY') return `未分类历史说明 · ${r.detail || ''}`
  return '未填写原因'
}
function isDoneMakeup(item: AttendanceLessonVO): boolean {
  return !!item.makeup && !!item.makeup.lessonDate && ['COMPLETED', 'PARTIAL'].includes(item.makeup.status)
}
const completedMakeupCount = computed(
  () => (data.value?.deferrals.items ?? []).filter((item) => isDoneMakeup(item)).length,
)
const summaryCards = computed(() => {
  const s = data.value?.summary
  if (!s) return []
  return [
    { label: '已上', value: s.completedCount, unit: '节' },
    { label: '部分上课', value: s.partialCount, unit: '节' },
    { label: '请假', value: s.leaveCount, unit: '节' },
    { label: '暂停待排', value: s.pausedPendingCount, unit: '节' },
    { label: '待上', value: s.waitingCount, unit: '节' },
    { label: '已到课', value: s.attendedCount, unit: '节' },
    { label: '未到课', value: s.notAttendedCount, unit: '节' },
    { label: '实上', value: formatMinutes(s.actualMinutes), unit: '' },
    { label: '少上', value: formatMinutes(s.shortMinutes), unit: '' },
    { label: '顺延已上', value: s.makeupAttendedCount, unit: '节' },
  ]
})

async function load(): Promise<void> {
  const my = ++seq
  loading.value = true
  error.value = false
  try {
    const res = await getWorkbenchAttendance(
      cleanParams({ month: month.value || undefined, studentId: studentId.value ?? undefined }),
    )
    if (my !== seq) return
    data.value = res
  } catch {
    if (my !== seq) return
    error.value = true
  } finally {
    if (my === seq) {
      loading.value = false
      loaded.value = true
    }
  }
}

onMounted(() => {
  void load()
})

async function onFilterChange(): Promise<void> {
  returnMonth.value = null
  locatedLessonId.value = null
  historyExpanded.value = false
  hideHoverNow()
  await load()
}

async function scrollLocated(): Promise<void> {
  await nextTick()
  if (locatedLessonId.value === null) return
  const el = document.querySelector(`[data-attendance-lesson="${locatedLessonId.value}"]`) as HTMLElement | null
  el?.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
}

async function goMakeup(item: AttendanceLessonVO): Promise<void> {
  const m = item.makeup
  if (!m || !isDoneMakeup(item) || !m.lessonDate) return
  returnMonth.value = monthText.value
  locatedLessonId.value = m.lessonId
  month.value = m.lessonDate.slice(0, 7)
  hideHoverNow()
  await load()
  await scrollLocated()
}

async function backToOriginal(): Promise<void> {
  const target = returnMonth.value
  if (!target) return
  month.value = target
  returnMonth.value = null
  locatedLessonId.value = null
  await load()
}

async function jumpToPendingMonth(target: string): Promise<void> {
  month.value = target
  returnMonth.value = null
  locatedLessonId.value = null
  historyExpanded.value = false
  hideHoverNow()
  await load()
}

/* 悬停详情：延迟约 250ms 出现，卡片自身可进入并保持；点击 / 键盘 / 触摸固定到抽屉。 */
const hover = ref<HoverState | null>(null)
let showTimer: ReturnType<typeof setTimeout> | null = null
let hideTimer: ReturnType<typeof setTimeout> | null = null
function clearTimers(): void {
  if (showTimer) clearTimeout(showTimer)
  if (hideTimer) clearTimeout(hideTimer)
  showTimer = null
  hideTimer = null
}
function hideHoverNow(): void {
  clearTimers()
  hover.value = null
}
function scheduleHover(item: AttendanceLessonVO, event: MouseEvent): void {
  clearTimers()
  const el = event.currentTarget as HTMLElement
  showTimer = setTimeout(() => {
    showTimer = null
    if (drawerOpen.value) return
    const r = el.getBoundingClientRect()
    const width = 360
    const estimatedHeight = 340
    const left = Math.max(8, Math.min(r.left, window.innerWidth - width - 8))
    const top = r.bottom + 8 + estimatedHeight > window.innerHeight ? Math.max(8, r.top - estimatedHeight - 8) : r.bottom + 8
    hover.value = { item, left, top }
  }, 250)
}
function onTriggerLeave(): void {
  if (showTimer) {
    clearTimeout(showTimer)
    showTimer = null
  }
  if (hideTimer) clearTimeout(hideTimer)
  hideTimer = setTimeout(() => {
    hover.value = null
    hideTimer = null
  }, 180)
}
function onCardEnter(): void {
  if (hideTimer) clearTimeout(hideTimer)
  hideTimer = null
}
function onCardLeave(): void {
  if (hideTimer) clearTimeout(hideTimer)
  hideTimer = setTimeout(() => {
    hover.value = null
    hideTimer = null
  }, 180)
}

const pinned = ref<AttendanceLessonVO | null>(null)
const pinnedTrails = ref<AttendanceLessonVO[]>([])
const drawerOpen = ref(false)
let lastTrigger: HTMLElement | null = null
function openPinned(item: AttendanceLessonVO, event?: Event, trails: AttendanceLessonVO[] = []): void {
  hideHoverNow()
  pinned.value = item
  pinnedTrails.value = trails
  lastTrigger = ((event?.currentTarget as HTMLElement | null) ?? (document.activeElement as HTMLElement | null)) ?? null
  drawerOpen.value = true
}
function onDrawerClosed(): void {
  void nextTick(() => lastTrigger?.focus?.())
}
onBeforeUnmount(() => {
  clearTimers()
  seq++
})
</script>

<template>
  <div class="attendance-panel">
    <div class="attendance-filters">
      <el-date-picker
        v-model="month"
        type="month"
        value-format="YYYY-MM"
        format="YYYY年MM月"
        placeholder="默认当前月"
        clearable
        :disabled="loading"
        style="width: 160px"
        @change="onFilterChange"
      />
      <div class="attendance-student-filter">
        <StudentSelect v-model="studentId" placeholder="全部学生" :disabled="loading" @change="onFilterChange" />
      </div>
      <el-button :loading="loading" @click="load">刷新</el-button>
      <span v-if="loaded && !error && data" class="attendance-month-label">{{ data.month }} 上课情况</span>
    </div>

    <div v-if="loading" class="attendance-state" role="status">正在加载上课情况…</div>
    <div v-else-if="error" class="attendance-state attendance-error" role="alert">
      <span>上课情况加载失败，请重试</span>
      <el-button size="small" text type="primary" @click="load">重试</el-button>
    </div>
    <div v-else-if="!data" class="attendance-state">暂无可展示的数据</div>
    <template v-else>
      <div v-if="returnMonth" class="attendance-return">
        <span>正在查看补课月份 {{ data.month }}。</span>
        <el-button size="small" text type="primary" @click="backToOriginal">返回原月份 {{ returnMonth }}</el-button>
      </div>

      <div class="attendance-summary">
        <div v-for="card in summaryCards" :key="card.label" class="attendance-summary-card">
          <span class="attendance-summary-label">{{ card.label }}</span>
          <strong class="attendance-summary-value">{{ card.value }}<small v-if="card.unit">{{ card.unit }}</small></strong>
        </div>
      </div>

      <div v-if="!data.lessons.length && !data.deferrals.items.length && !data.slots.length" class="attendance-empty">
        本月暂无有日期的上课记录，也没有本月顺延记录。
      </div>

      <section class="attendance-deferrals">
        <div class="attendance-section-head">
          <strong>顺延待补</strong>
          <span class="attendance-count-pill">本月待排 {{ data.deferrals.currentPendingCount }}</span>
          <span class="attendance-count-pill">本月已排待上 {{ data.deferrals.currentScheduledCount }}</span>
          <span class="attendance-count-pill">本月已补 {{ completedMakeupCount }}</span>
        </div>
        <div v-if="data.deferrals.historyPendingCount > 0" class="attendance-history-warning">
          <span>历史遗留：还有 {{ data.deferrals.historyPendingCount }} 条更早月份的顺延待排未处理。</span>
          <el-button
            size="small"
            text
            type="warning"
            :aria-expanded="historyExpanded"
            @click="historyExpanded = !historyExpanded"
          >
            {{ historyExpanded ? '收起原月份' : '查看原月份' }}
          </el-button>
          <div v-if="historyExpanded" class="attendance-history-months">
            <el-button
              v-for="entry in data.deferrals.historyPendingMonths"
              :key="entry.month"
              size="small"
              plain
              @click="jumpToPendingMonth(entry.month)"
            >
              {{ entry.month }} · 待补 {{ entry.count }} 条
            </el-button>
          </div>
        </div>
        <div v-if="!data.deferrals.items.length" class="attendance-muted">本月没有新增顺延记录</div>
        <div
          v-for="item in data.deferrals.items"
          :key="`defer-${item.lesson.id}`"
          class="attendance-deferral-row"
          tabindex="0"
          role="button"
          @click="openPinned(item, $event)"
          @keydown.enter.prevent="openPinned(item, $event)"
          @keydown.space.prevent="openPinned(item, $event)"
        >
          <div class="attendance-deferral-main">
            <strong>{{ item.lesson.studentName }}</strong>
            <span>{{ item.lesson.subjectName }}</span>
            <span class="attendance-pill">{{ item.lesson.status === 'DEFERRED_SCHEDULED' ? '已排待上' : '待排' }}</span>
            <span class="attendance-muted">原日期：{{ item.originalDate || '原日期未知' }}</span>
          </div>
          <div class="attendance-deferral-reason">{{ item.reason.state === 'NONE' ? '未找到原因记录' : reasonShort(item) }}</div>
          <el-button
            v-if="isDoneMakeup(item)"
            size="small"
            type="primary"
            plain
            @click.stop="goMakeup(item)"
          >
            已补 {{ item.makeup?.lessonDate }} · 查看补课
          </el-button>
          <span v-else class="attendance-muted">
            {{ item.makeup ? `已排待上 ${item.makeup.lessonDate}，尚未完成` : '尚未安排已上的补课' }}
          </span>
        </div>
      </section>

      <div v-if="data.slots.length" class="attendance-grid-scroll">
        <table class="attendance-grid">
          <thead>
            <tr>
              <th class="attendance-date-col attendance-date-head">日期</th>
              <th v-for="slot in data.slots" :key="slot.key" class="attendance-slot-head">
                <div>{{ slot.slotName }}</div>
                <small>{{ slot.slotStart }}-{{ slot.slotEnd }}</small>
              </th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="day in days"
              :key="day.date"
              :class="{ 'attendance-today': day.isToday, 'attendance-weekend': day.isWeekend }"
            >
              <th class="attendance-date-col" scope="row">
                <div>{{ day.label }} <span v-if="day.isToday" class="attendance-today-tag">今天</span></div>
                <small>{{ day.weekdayLabel }}</small>
              </th>
              <td v-for="slot in data.slots" :key="slot.key" class="attendance-cell">
                <div
                  v-for="item in cellItems(day.date, slot)"
                  :key="`${item.lesson.id}-${day.date}-${item.lesson.studentId}`"
                  class="attendance-card"
                  :class="{
                    'attendance-card-trail': isTrail(item),
                    'attendance-card-paused': item.lesson.pausedPending && item.lesson.status === 'PENDING',
                    'attendance-card-located': locatedLessonId === item.lesson.id,
                  }"
                  :data-attendance-lesson="item.lesson.id"
                  tabindex="0"
                  role="button"
                  :aria-label="`${item.lesson.studentName} ${item.lesson.subjectName} ${statusText(item)}，查看详情`"
                  @click="openPinned(item, $event, cellTrails(day.date, slot, item))"
                  @keydown.enter.prevent="openPinned(item, $event, cellTrails(day.date, slot, item))"
                  @keydown.space.prevent="openPinned(item, $event, cellTrails(day.date, slot, item))"
                  @mouseenter="scheduleHover(item, $event)"
                  @mouseleave="onTriggerLeave"
                >
                  <span v-if="item.lesson.isMakeup || item.lesson.originType === 'MAKEUP'" class="attendance-makeup-badge">顺延</span>
                  <div v-if="!singleStudent" class="attendance-card-name">{{ item.lesson.studentName }}</div>
                  <div class="attendance-card-subject">{{ item.lesson.subjectName }}</div>
                  <div class="attendance-card-result">{{ statusText(item) }}</div>
                  <template v-if="needsReason(item)">
                    <div class="attendance-card-reason" :class="{ 'attendance-missing': item.reason.state === 'MISSING' }">
                      {{ reasonShort(item) }}
                    </div>
                    <div v-if="item.reason.attachments.length" class="attendance-card-thumbs">
                      <el-image
                        v-for="(image, index) in item.reason.attachments"
                        :key="image.id"
                        :src="image.url"
                        :preview-src-list="item.reason.attachments.map((a) => a.url)"
                        :initial-index="index"
                        :preview-teleported="true"
                        fit="cover"
                        class="attendance-card-thumb"
                        @click.stop
                      />
                    </div>
                    <div v-else class="attendance-card-noimage">无图片</div>
                  </template>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else-if="data.lessons.length" class="attendance-empty">本月尚无可用时隙快照</div>
    </template>

    <Teleport to="body">
      <div
        v-if="hover"
        class="attendance-hover-card"
        :style="{ left: `${hover.left}px`, top: `${hover.top}px` }"
        role="tooltip"
        @mouseenter="onCardEnter"
        @mouseleave="onCardLeave"
      >
        <AttendanceDetail :item="hover.item" />
      </div>
      <el-drawer
        v-model="drawerOpen"
        title="上课详情"
        size="420px"
        append-to-body
        :destroy-on-close="false"
        @closed="onDrawerClosed"
      >
        <AttendanceDetail v-if="pinned" :item="pinned" :trails="pinnedTrails" />
      </el-drawer>
    </Teleport>
  </div>
</template>

<style scoped>
.attendance-panel {
  min-width: 0;
}
.attendance-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}
.attendance-student-filter {
  width: 190px;
}
.attendance-month-label {
  color: #4e5969;
  font-size: 13px;
}
.attendance-state {
  min-height: 180px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #4e5969;
  background: #fff;
  border-radius: 8px;
}
.attendance-error {
  color: #d03050;
}
.attendance-return {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  padding: 8px 12px;
  background: #e8f3ff;
  border-radius: 6px;
  font-size: 13px;
}
.attendance-summary {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(104px, 1fr));
  gap: 8px;
  margin-bottom: 14px;
}
.attendance-summary-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  background: #fff;
  border: 1px solid #e5e6eb;
  border-radius: 8px;
}
.attendance-summary-label {
  color: #86909c;
  font-size: 12px;
}
.attendance-summary-value {
  font-size: 18px;
  color: #1d2129;
}
.attendance-summary-value small {
  margin-left: 3px;
  font-size: 12px;
  font-weight: 400;
  color: #86909c;
}
.attendance-empty {
  padding: 16px;
  margin-bottom: 12px;
  color: #86909c;
  background: #fff;
  border-radius: 8px;
  font-size: 13px;
}
.attendance-deferrals {
  padding: 12px;
  margin-bottom: 14px;
  background: #fff;
  border: 1px solid #e5e6eb;
  border-radius: 8px;
}
.attendance-section-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.attendance-count-pill,
.attendance-pill {
  padding: 1px 8px;
  border-radius: 10px;
  font-size: 12px;
  color: #4e5969;
  background: #f2f3f5;
}
.attendance-history-warning {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 8px;
  margin-bottom: 8px;
  padding: 7px 10px;
  color: #ad4e00;
  background: #fff7e8;
  border: 1px solid #ffd591;
  border-radius: 6px;
  font-size: 13px;
}
.attendance-history-months {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  width: 100%;
  padding-top: 4px;
}
.attendance-muted {
  color: #86909c;
  font-size: 12px;
}
.attendance-deferral-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 12px;
  padding: 8px 4px;
  border-top: 1px solid #f2f3f5;
  outline: none;
}
.attendance-deferral-row:focus-visible {
  box-shadow: 0 0 0 2px #94bfff;
  border-radius: 4px;
}
.attendance-deferral-main {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.attendance-deferral-reason {
  flex: 1 1 220px;
  min-width: 0;
  color: #8a4b00;
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-word;
}
.attendance-grid-scroll {
  max-height: 68vh;
  overflow: auto;
  background: #fff;
  border: 1px solid #e5e6eb;
  border-radius: 8px;
}
.attendance-grid {
  width: 100%;
  min-width: 760px;
  border-collapse: separate;
  border-spacing: 0;
  table-layout: fixed;
  font-size: 13px;
}
.attendance-grid th,
.attendance-grid td {
  border-right: 1px solid #f0f2f5;
  border-bottom: 1px solid #f0f2f5;
  vertical-align: top;
}
.attendance-slot-head {
  position: sticky;
  top: 0;
  z-index: 2;
  padding: 8px 6px;
  background: #f7f8fa;
  color: #1d2129;
  font-weight: 600;
  text-align: center;
}
.attendance-slot-head small {
  display: block;
  font-weight: 400;
  color: #86909c;
  font-size: 11px;
  margin-top: 2px;
}
.attendance-date-col {
  position: sticky;
  left: 0;
  z-index: 1;
  width: 88px;
  padding: 8px;
  background: #f7f8fa;
  text-align: left;
  font-weight: 500;
  color: #4e5969;
}
.attendance-date-col small {
  color: #86909c;
  font-weight: 400;
  font-size: 11px;
}
.attendance-date-head {
  top: 0;
  z-index: 4;
}
.attendance-today .attendance-date-col {
  background: #e8f3ff;
  color: #165dff;
}
.attendance-today td {
  background: #f7fbff;
}
.attendance-weekend .attendance-date-col {
  color: #86909c;
}
.attendance-weekend td {
  background: #fafafa;
}
.attendance-today-tag {
  display: inline-block;
  margin-left: 2px;
  padding: 0 4px;
  border-radius: 3px;
  background: #165dff;
  color: #fff;
  font-size: 10px;
  font-weight: 400;
  vertical-align: middle;
}
.attendance-cell {
  padding: 5px;
  height: 54px;
}
.attendance-card {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 6px 7px;
  margin-bottom: 5px;
  border: 1px solid #c9e2ff;
  border-radius: 6px;
  background: #f0f7ff;
  outline: none;
  cursor: pointer;
  min-height: 38px;
}
.attendance-card:last-child {
  margin-bottom: 0;
}
.attendance-card:hover,
.attendance-card:focus-visible {
  border-color: #165dff;
  box-shadow: 0 0 0 2px rgba(22, 93, 255, 0.12);
}
.attendance-card-located {
  border-color: #ff7d00;
  box-shadow: 0 0 0 2px rgba(255, 125, 0, 0.22);
}
.attendance-card-paused {
  background: #fff7e8;
  border-color: #ffd591;
}
.attendance-card-trail {
  background: transparent;
  border: 1px dashed #c9cdd4;
  color: #86909c;
}
.attendance-card-name {
  font-weight: 600;
  padding-right: 30px;
  overflow-wrap: anywhere;
}
.attendance-card-subject {
  color: #4e5969;
  font-size: 12px;
  overflow-wrap: anywhere;
}
.attendance-card-result {
  font-size: 13px;
  font-weight: 500;
  color: #165dff;
}
.attendance-card-paused .attendance-card-result {
  color: #ad4e00;
}
.attendance-card-trail .attendance-card-result {
  color: #86909c;
  font-weight: 400;
}
.attendance-card-reason {
  font-size: 11px;
  line-height: 1.5;
  color: #8a4b00;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.attendance-card-reason.attendance-missing {
  color: #d03050;
}
.attendance-card-thumbs {
  display: flex;
  gap: 3px;
  flex-wrap: wrap;
  margin-top: 2px;
}
.attendance-card-thumb {
  width: 28px;
  height: 28px;
  border-radius: 3px;
  border: 1px solid #ffd591;
}
.attendance-card-noimage {
  font-size: 10px;
  color: #86909c;
}
.attendance-makeup-badge {
  display: inline-block;
  padding: 0 5px;
  border-radius: 3px;
  background: #00a870;
  color: #fff;
  font-size: 10px;
  line-height: 16px;
  font-weight: 500;
  align-self: flex-start;
}
.attendance-card > .attendance-makeup-badge {
  position: absolute;
  top: -1px;
  right: -1px;
  border-radius: 0 5px 0 5px;
}
.attendance-hover-card {
  position: fixed;
  z-index: 3000;
  width: 360px;
  max-height: 420px;
  overflow: auto;
  padding: 12px;
  background: #fff;
  border: 1px solid #e5e6eb;
  border-radius: 8px;
  box-shadow: 0 8px 28px rgba(29, 33, 41, 0.16);
}
@media (max-width: 720px) {
  .attendance-filters {
    align-items: stretch;
  }
  .attendance-student-filter {
    width: 100%;
  }
  .attendance-hover-card {
    display: none;
  }
  .attendance-grid-scroll {
    max-height: 62vh;
  }
}
</style>
