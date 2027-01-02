<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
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

/** 月份由月度明细统一控制；不传时保持原行为（服务端当月）。 */
const props = withDefaults(
  defineProps<{
    month?: string
  }>(),
  { month: '' },
)
const emit = defineEmits<{ (e: 'update:month', value: string): void }>()

const month = ref(props.month)
const studentId = ref<number | null>(null)
const data = ref<AttendanceMonthVO | null>(null)
const loading = ref(false)
const error = ref(false)
const loaded = ref(false)
const locatedLessonId = ref<number | null>(null)
const returnMonth = ref<string | null>(null)
const historyExpanded = ref(false)
const deferralsOpen = ref(false)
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
const slotKey = (slot: { slotName: string; slotStart: string; slotEnd: string }): string => {
  return `${slot.slotName ?? ''}|${normTime(slot.slotStart)}|${normTime(slot.slotEnd)}`
};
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
const cellItems = (date: string, slot: AttendanceSlotVO): AttendanceLessonVO[] => {
  const group = cells.value.get(`${date}|${slotKey(slot)}`)
  if (!group) return []
  return group.live.length ? group.live : group.trails
};
/** 同格被隐藏的留痕课次，进详情展示 */
const cellTrails = (date: string, slot: AttendanceSlotVO, item: AttendanceLessonVO): AttendanceLessonVO[] => {
  const group = cells.value.get(`${date}|${slotKey(slot)}`)
  if (!group || !group.live.includes(item)) return []
  return group.trails
};
const statusText = (item: AttendanceLessonVO): string => {
  const l = item.lesson
  if (l.status === 'PENDING') return l.pausedPending ? '暂停待排' : '待上'
  if (l.status === 'COMPLETED') return '已上'
  if (l.status === 'PARTIAL') return `部分 ${l.actualMinutes ?? 0}/${l.plannedMinutes}`
  if (l.status === 'LEAVE') return '请假'
  if (l.status === 'RESCHEDULED') return '已调课'
  if (l.status === 'CANCELLED') return '已取消'
  return l.statusLabel || l.status
};
const needsReason = (item: AttendanceLessonVO): boolean => {
  return item.lesson.status === 'LEAVE' || (item.lesson.status === 'PENDING' && item.lesson.pausedPending)
};
const reasonShort = (item: AttendanceLessonVO): string => {
  const r = item.reason
  if (r.state === 'STRUCTURED') return `${r.typeLabel || r.type || ''} · ${r.detail || ''}`
  if (r.state === 'LEGACY') return `未分类历史说明 · ${r.detail || ''}`
  return '未填写原因'
};
const isDoneMakeup = (item: AttendanceLessonVO): boolean => {
  return !!item.makeup && !!item.makeup.lessonDate && ['COMPLETED', 'PARTIAL'].includes(item.makeup.status)
};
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
const coreSummary = computed(() =>
  summaryCards.value.filter((card) => card.label !== '已到课' && card.label !== '未到课'),
)
const hasDeferrals = computed(() => {
  const d = data.value?.deferrals
  if (!d) return false
  return (
    d.items.length > 0 ||
    d.currentPendingCount > 0 ||
    d.currentScheduledCount > 0 ||
    d.historyPendingCount > 0 ||
    completedMakeupCount.value > 0
  )
})

const load = async (): Promise<void> => {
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
};

onMounted(() => {
  void load()
})

watch(
  () => props.month,
  (next) => {
    if (!next || next === month.value) return
    month.value = next
    resetMonthView()
    void load()
  },
)

/** 下拉筛选或「返回原月份」时清掉临时定位状态，但保留用户选择的月份。 */
// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
function resetMonthView(): void {
  data.value = null
  returnMonth.value = null
  locatedLessonId.value = null
  historyExpanded.value = false
  deferralsOpen.value = false
  hideHoverNow()
}

/** 面板内的月份跳转先本地生效并通知父级；父级回传同一月份时不会重复请求。 */
const switchMonth = async (target: string): Promise<void> => {
  if (target === month.value) return
  month.value = target
  data.value = null
  historyExpanded.value = false
  deferralsOpen.value = false
  hideHoverNow()
  emit('update:month', target)
  await load()
};

const onFilterChange = async (): Promise<void> => {
  returnMonth.value = null
  locatedLessonId.value = null
  historyExpanded.value = false
  deferralsOpen.value = false
  hideHoverNow()
  await load()
};

const scrollLocated = async (): Promise<void> => {
  await nextTick()
  if (locatedLessonId.value === null) return
  const el = document.querySelector(`[data-attendance-lesson="${locatedLessonId.value}"]`) as HTMLElement | null
  el?.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
};

const goMakeup = async (item: AttendanceLessonVO): Promise<void> => {
  const m = item.makeup
  if (!m || !isDoneMakeup(item) || !m.lessonDate) return
  returnMonth.value = monthText.value
  locatedLessonId.value = m.lessonId
  await switchMonth(m.lessonDate.slice(0, 7))
  await scrollLocated()
};

const backToOriginal = async (): Promise<void> => {
  const target = returnMonth.value
  if (!target) return
  returnMonth.value = null
  locatedLessonId.value = null
  await switchMonth(target)
};

const jumpToPendingMonth = async (target: string): Promise<void> => {
  returnMonth.value = null
  locatedLessonId.value = null
  await switchMonth(target)
};

/* 悬停详情：延迟约 250ms 出现，卡片自身可进入并保持；点击 / 键盘 / 触摸固定到抽屉。 */
const hover = ref<HoverState | null>(null)
let showTimer: ReturnType<typeof setTimeout> | null = null
let hideTimer: ReturnType<typeof setTimeout> | null = null
const clearTimers = (): void => {
  if (showTimer) clearTimeout(showTimer)
  if (hideTimer) clearTimeout(hideTimer)
  showTimer = null
  hideTimer = null
};
// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
function hideHoverNow(): void {
  clearTimers()
  hover.value = null
}
const scheduleHover = (item: AttendanceLessonVO, event: MouseEvent): void => {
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
};
const onTriggerLeave = (): void => {
  if (showTimer) {
    clearTimeout(showTimer)
    showTimer = null
  }
  if (hideTimer) clearTimeout(hideTimer)
  hideTimer = setTimeout(() => {
    hover.value = null
    hideTimer = null
  }, 180)
};
const onCardEnter = (): void => {
  if (hideTimer) clearTimeout(hideTimer)
  hideTimer = null
};
const onCardLeave = (): void => {
  if (hideTimer) clearTimeout(hideTimer)
  hideTimer = setTimeout(() => {
    hover.value = null
    hideTimer = null
  }, 180)
};

const pinned = ref<AttendanceLessonVO | null>(null)
const pinnedTrails = ref<AttendanceLessonVO[]>([])
const drawerOpen = ref(false)
let lastTrigger: HTMLElement | null = null
const openPinned = (item: AttendanceLessonVO, event?: Event, trails: AttendanceLessonVO[] = []): void => {
  hideHoverNow()
  pinned.value = item
  pinnedTrails.value = trails
  lastTrigger = ((event?.currentTarget as HTMLElement | null) ?? (document.activeElement as HTMLElement | null)) ?? null
  drawerOpen.value = true
};
const onDrawerClosed = (): void => {
  void nextTick(() => lastTrigger?.focus?.())
};
onBeforeUnmount(() => {
  clearTimers()
  seq++
})
</script>

<template>
  <div class="attendance-panel">
    <div class="attendance-toolbar">
      <div class="attendance-filters">
        <div class="attendance-student-filter">
          <StudentSelect v-model="studentId" placeholder="全部学生" :disabled="loading" @change="onFilterChange" />
        </div>
        <el-button :loading="loading" @click="load">刷新</el-button>
        <span v-if="loaded && !error && data" class="attendance-month-label">{{ data.month }} 上课情况</span>
      </div>
      <div v-if="loaded && !error && data" class="attendance-tools">
        <span v-if="data.deferrals.historyPendingCount > 0" class="attendance-history-hint">
          历史待补 {{ data.deferrals.historyPendingCount }} 条
        </span>
        <button v-if="hasDeferrals" type="button" class="attendance-deferral-entry" @click="deferralsOpen = true">
          <strong>顺延待补</strong>
          <span>
            待排 {{ data.deferrals.currentPendingCount }} · 已排待上 {{ data.deferrals.currentScheduledCount }} · 已补
            {{ completedMakeupCount }}
          </span>
        </button>
      </div>
    </div>

    <div v-if="loading" class="attendance-state" role="status">正在加载上课情况…</div>
    <div v-else-if="error" class="attendance-state attendance-error" role="alert">
      <span>上课情况加载失败，请重试</span>
      <el-button link type="primary" @click="load">重试</el-button>
    </div>
    <div v-else-if="!data" class="attendance-state">暂无可展示的数据</div>
    <template v-else>
      <div v-if="returnMonth" class="attendance-return">
        <span>正在查看补课月份 {{ data.month }}。</span>
        <el-button link type="primary" @click="backToOriginal">返回原月份 {{ returnMonth }}</el-button>
      </div>

      <div v-if="summaryCards.length" class="attendance-summary-line">
        <div class="attendance-summary-list" aria-label="月度核心数字">
          <span v-for="card in coreSummary" :key="card.label" class="attendance-summary-item">
            <span class="attendance-summary-label">{{ card.label }}</span>
            <strong class="attendance-summary-value">{{ card.value }}<small v-if="card.unit">{{ card.unit }}</small></strong>
          </span>
        </div>
        <details class="attendance-summary-more">
          <summary>完整汇总</summary>
          <div class="attendance-summary attendance-summary-full">
            <div v-for="card in summaryCards" :key="`full-${card.label}`" class="attendance-summary-card">
              <span class="attendance-summary-label">{{ card.label }}</span>
              <strong class="attendance-summary-value">{{ card.value }}<small v-if="card.unit">{{ card.unit }}</small></strong>
            </div>
          </div>
        </details>
      </div>

      <div v-if="!data.lessons.length && !data.deferrals.items.length && !data.slots.length" class="attendance-empty">
        本月暂无有日期的上课记录，也没有本月顺延记录。
      </div>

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
        size="600px"
        append-to-body
        :destroy-on-close="false"
        @closed="onDrawerClosed"
      >
        <AttendanceDetail v-if="pinned" :item="pinned" :trails="pinnedTrails" />
      </el-drawer>
      <el-drawer v-model="deferralsOpen" title="顺延待补" size="600px" append-to-body>
        <section v-if="data" class="attendance-deferrals">
          <div class="attendance-section-head">
            <strong>顺延待补</strong>
            <span class="attendance-count-pill">本月待排 {{ data.deferrals.currentPendingCount }}</span>
            <span class="attendance-count-pill">本月已排待上 {{ data.deferrals.currentScheduledCount }}</span>
            <span class="attendance-count-pill">本月已补 {{ completedMakeupCount }}</span>
          </div>
          <div v-if="data.deferrals.historyPendingCount > 0" class="attendance-history-warning">
            <span>历史遗留：还有 {{ data.deferrals.historyPendingCount }} 条更早月份的顺延待排未处理。</span>
            <el-button
              link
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
      </el-drawer>
    </Teleport>
  </div>
</template>

<style scoped>
.attendance-panel {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}
.attendance-toolbar {
  display: flex;
  flex: 0 0 auto;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 6px 12px;
  margin-bottom: 8px;
}
.attendance-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 10px;
}
.attendance-student-filter {
  width: 180px;
}
.attendance-month-label {
  color: var(--el-text-color-regular);
  font-size: var(--wbv-font-sm);
}
.attendance-tools {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
}
.attendance-deferral-entry {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 9px;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-regular);
  font: inherit;
  font-size: var(--wbv-font-sm);
  cursor: pointer;
  white-space: nowrap;
}
.attendance-deferral-entry strong {
  color: var(--el-text-color-primary);
  font-weight: 600;
}
.attendance-deferral-entry:hover {
  border-color: var(--el-color-primary-light-5);
  color: var(--el-color-primary);
}
.attendance-history-hint {
  color: var(--el-color-warning);
  font-size: var(--wbv-font-sm);
}
.attendance-state {
  flex: 1 1 auto;
  min-height: 180px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: var(--el-text-color-regular);
  background: var(--el-bg-color);
  border-radius: 8px;
}
.attendance-error {
  color: var(--el-color-danger);
}
.attendance-return {
  display: flex;
  flex: 0 0 auto;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  padding: 8px 12px;
  background: var(--el-color-primary-light-9);
  border-radius: 6px;
  font-size: var(--wbv-font-sm);
}
.attendance-summary-line {
  display: flex;
  flex: 0 0 auto;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 4px 12px;
  margin-bottom: 8px;
  min-width: 0;
}
.attendance-summary-list {
  display: flex;
  flex: 1 1 auto;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 2px 14px;
  min-width: 0;
}
.attendance-summary-item {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  color: var(--el-text-color-secondary);
  font-size: var(--wbv-font-sm);
  white-space: nowrap;
}
.attendance-summary-item .attendance-summary-value {
  color: var(--el-text-color-primary);
  font-size: var(--wbv-font-base);
  font-weight: 600;
}
.attendance-summary-more {
  flex: 0 0 auto;
  margin-left: auto;
  color: var(--el-color-primary);
  font-size: var(--wbv-font-sm);
}
.attendance-summary-more[open] {
  flex-basis: 100%;
}
.attendance-summary-more > summary {
  padding: 1px 2px;
  cursor: pointer;
  list-style: none;
  text-align: right;
  white-space: nowrap;
}
.attendance-summary-more > summary::-webkit-details-marker {
  display: none;
}
.attendance-summary-full {
  margin-top: 6px;
  padding: 8px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  background: var(--el-bg-color);
}
.attendance-summary {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(104px, 1fr));
  gap: 8px;
}
.attendance-summary-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
}
.attendance-summary-label {
  color: var(--el-text-color-secondary);
  font-size: var(--wbv-font-sm);
}
.attendance-summary-value {
  font-size: var(--wbv-font-xl);
  color: var(--el-text-color-primary);
}
.attendance-summary-value small {
  margin-left: 3px;
  font-size: var(--wbv-font-sm);
  font-weight: 400;
  color: var(--el-text-color-secondary);
}
.attendance-empty {
  flex: 0 0 auto;
  padding: 12px;
  margin-bottom: 8px;
  color: var(--el-text-color-secondary);
  background: var(--el-bg-color);
  border-radius: 8px;
  font-size: var(--wbv-font-sm);
}
.attendance-deferrals {
  padding: 0;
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
  font-size: var(--wbv-font-sm);
  color: var(--el-text-color-regular);
  background: var(--el-fill-color-light);
}
.attendance-history-warning {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 8px;
  margin-bottom: 8px;
  padding: 7px 10px;
  color: var(--el-color-warning);
  background: var(--el-color-warning-light-9);
  border: 1px solid var(--el-color-warning-light-5);
  border-radius: 6px;
  font-size: var(--wbv-font-sm);
}
.attendance-history-months {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  width: 100%;
  padding-top: 4px;
}
.attendance-muted {
  color: var(--el-text-color-secondary);
  font-size: var(--wbv-font-sm);
}
.attendance-deferral-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 12px;
  padding: 8px 4px;
  border-top: 1px solid var(--el-fill-color-light);
  outline: none;
}
.attendance-deferral-row:focus-visible {
  box-shadow: 0 0 0 2px var(--el-color-primary-light-5);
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
  color: var(--el-color-warning-dark-2);
  font-size: var(--wbv-font-sm);
  white-space: pre-wrap;
  word-break: break-word;
}
.attendance-grid-scroll {
  flex: 1 1 auto;
  min-height: 0;
  overflow: auto;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
}
.attendance-grid {
  width: 100%;
  min-width: 760px;
  border-collapse: separate;
  border-spacing: 0;
  table-layout: fixed;
  font-size: var(--wbv-font-sm);
}
.attendance-grid th,
.attendance-grid td {
  border-right: 1px solid var(--el-border-color-lighter);
  border-bottom: 1px solid var(--el-border-color-lighter);
  vertical-align: top;
}
.attendance-slot-head {
  position: sticky;
  top: 0;
  z-index: 2;
  padding: 6px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-primary);
  font-weight: 600;
  text-align: center;
}
.attendance-slot-head small {
  display: block;
  font-weight: 400;
  color: var(--el-text-color-secondary);
  font-size: var(--wbv-font-xs);
  margin-top: 2px;
}
.attendance-date-col {
  position: sticky;
  left: 0;
  z-index: 1;
  width: 82px;
  padding: 6px 8px;
  background: var(--el-fill-color-light);
  text-align: left;
  font-weight: 500;
  color: var(--el-text-color-regular);
}
.attendance-date-col small {
  color: var(--el-text-color-secondary);
  font-weight: 400;
  font-size: var(--wbv-font-xs);
}
.attendance-date-head {
  top: 0;
  z-index: 4;
}
.attendance-today .attendance-date-col {
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}
.attendance-today td {
  background: var(--el-color-primary-light-9);
}
.attendance-weekend .attendance-date-col {
  color: var(--el-text-color-secondary);
}
.attendance-weekend td {
  background: var(--el-fill-color-lighter);
}
.attendance-today-tag {
  display: inline-block;
  margin-left: 2px;
  padding: 0 4px;
  border-radius: 3px;
  background: var(--el-color-primary);
  color: var(--el-color-white);
  font-size: var(--wbv-font-xs);
  font-weight: 400;
  vertical-align: middle;
}
.attendance-cell {
  padding: 4px;
  height: 42px;
}
.attendance-card {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 1px;
  padding: 4px 6px;
  margin-bottom: 4px;
  border: 1px solid var(--el-color-primary-light-7);
  border-radius: 6px;
  background: var(--el-color-primary-light-9);
  outline: none;
  cursor: pointer;
  min-height: 32px;
}
.attendance-card:last-child {
  margin-bottom: 0;
}
.attendance-card:hover,
.attendance-card:focus-visible {
  border-color: var(--el-color-primary);
  box-shadow: 0 0 0 2px var(--el-color-primary-light-8);
}
.attendance-card-located {
  border-color: var(--el-color-warning);
  box-shadow: 0 0 0 2px var(--el-color-warning-light-7);
}
.attendance-card-paused {
  background: var(--el-color-warning-light-9);
  border-color: var(--el-color-warning-light-5);
}
.attendance-card-trail {
  background: transparent;
  border: 1px dashed var(--el-border-color);
  color: var(--el-text-color-secondary);
}
.attendance-card-name {
  font-weight: 600;
  padding-right: 30px;
  overflow-wrap: anywhere;
}
.attendance-card-subject {
  color: var(--el-text-color-regular);
  font-size: var(--wbv-font-sm);
  overflow-wrap: anywhere;
}
.attendance-card-result {
  font-size: var(--wbv-font-sm);
  font-weight: 500;
  color: var(--el-color-primary);
}
.attendance-card-paused .attendance-card-result {
  color: var(--el-color-warning);
}
.attendance-card-trail .attendance-card-result {
  color: var(--el-text-color-secondary);
  font-weight: 400;
}
.attendance-card-reason {
  font-size: var(--wbv-font-xs);
  line-height: 1.5;
  color: var(--el-color-warning-dark-2);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.attendance-card-reason.attendance-missing {
  color: var(--el-color-danger);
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
  border: 1px solid var(--el-color-warning-light-5);
}
.attendance-card-noimage {
  font-size: var(--wbv-font-xs);
  color: var(--el-text-color-secondary);
}
.attendance-makeup-badge {
  display: inline-block;
  padding: 0 5px;
  border-radius: 3px;
  background: var(--el-color-success);
  color: var(--el-color-white);
  font-size: var(--wbv-font-xs);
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
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
  box-shadow: var(--el-box-shadow-light);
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
}
</style>
