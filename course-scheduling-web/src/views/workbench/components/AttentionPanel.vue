<script setup lang="ts">
import { computed } from 'vue'
import { ArrowRight } from '@element-plus/icons-vue'
import type { RefundPendingVO } from '@/types/billing'
import type { WorkbenchLessonVO } from '@/types/workbench'
import { formatYuan } from '@/utils/money'
import { shortDate } from '@/utils/date'

/**
 * 今日页右侧「需要接着处理」：只列最需要接着办的漏记、上月漏点与未挂账退款。
 * 这里的条数全部来自服务端，不以已加载的列表长度冒充总数。
 */
const props = defineProps<{
  pendingLessons: WorkbenchLessonVO[]
  pendingCount: number
  missedLessons: WorkbenchLessonVO[]
  missedCount: number
  missedMonth?: string
  todos: RefundPendingVO[]
  legacyPendingCount?: number
  deferredPendingCount?: number
  pausedStudentCount?: number
  loading?: boolean
}>()

const emit = defineEmits<{
  (e: 'open-month'): void
  (e: 'open-missed'): void
  (e: 'open-legacy'): void
  (e: 'open-deferred'): void
  (e: 'open-paused'): void
  (e: 'transfer', todo: RefundPendingVO): void
}>()

const shownPending = computed(() => props.pendingLessons.slice(0, 2))
const shownMissed = computed(() => props.missedLessons.slice(0, 2))
const shownTodos = computed(() => props.todos.slice(0, 2))
const legacyCount = computed(() => props.legacyPendingCount ?? 0)
const deferredCount = computed(() => props.deferredPendingCount ?? 0)
const pausedCount = computed(() => props.pausedStudentCount ?? 0)
const total = computed(
  () => props.pendingCount + props.missedCount + props.todos.length + legacyCount.value + deferredCount.value + pausedCount.value,
)
const shownTotal = computed(
  () =>
    shownPending.value.length +
    shownMissed.value.length +
    shownTodos.value.length +
    (legacyCount.value > 0 ? 1 : 0) +
    (deferredCount.value > 0 ? 1 : 0) +
    (pausedCount.value > 0 ? 1 : 0),
)
const hiddenTotal = computed(() => Math.max(0, total.value - shownTotal.value))

const missedMonthLabel = computed(() => {
  if (!props.missedMonth) return '上月'
  const month = Number(props.missedMonth.split('-')[1])
  return month ? `${month}月` : props.missedMonth
})
</script>

<template>
  <section class="att-card" aria-label="需要接着处理">
    <header class="att-head">
      <h2>需要接着处理</h2>
      <span class="att-count">{{ total }} 项</span>
    </header>

    <div v-if="total > 0" class="att-list">
      <button
        v-for="lesson in shownPending"
        :key="`pending-${lesson.lessonId}`"
        type="button"
        class="att-row"
        @click="emit('open-month')"
      >
        <span class="att-copy">
          <span class="att-type">本月漏记</span>
          <span class="att-title">{{ lesson.studentName }} · {{ shortDate(lesson.lessonDate) }}</span>
        </span>
        <span class="att-value">1 节 <el-icon :size="13"><ArrowRight /></el-icon></span>
      </button>

      <button
        v-for="lesson in shownMissed"
        :key="`missed-${lesson.lessonId}`"
        type="button"
        class="att-row"
        @click="emit('open-missed')"
      >
        <span class="att-copy">
          <span class="att-type">上月漏点</span>
          <span class="att-title">{{ lesson.studentName }} · {{ shortDate(lesson.lessonDate) }}</span>
        </span>
        <span class="att-value">1 节 <el-icon :size="13"><ArrowRight /></el-icon></span>
      </button>

      <button
        v-for="todo in shownTodos"
        :key="`todo-${todo.id}`"
        type="button"
        class="att-row"
        @click="emit('transfer', todo)"
      >
        <span class="att-copy">
          <span class="att-type">未挂账退款</span>
          <span class="att-title">{{ todo.studentName }} · {{ todo.subjectName }}</span>
        </span>
        <span class="att-value">{{ formatYuan(todo.amount) }} <el-icon :size="13"><ArrowRight /></el-icon></span>
      </button>

      <button v-if="legacyCount > 0" type="button" class="att-row" @click="emit('open-legacy')">
        <span class="att-copy">
          <span class="att-type">历史遗留待上课</span>
          <span class="att-title">早于上月的未办理课次</span>
        </span>
        <span class="att-value">{{ legacyCount }} 节 <el-icon :size="13"><ArrowRight /></el-icon></span>
      </button>

      <button v-if="deferredCount > 0" type="button" class="att-row" @click="emit('open-deferred')">
        <span class="att-copy">
          <span class="att-type">顺延待补</span>
          <span class="att-title">待安排补课的顺延课次</span>
        </span>
        <span class="att-value">{{ deferredCount }} 节 <el-icon :size="13"><ArrowRight /></el-icon></span>
      </button>

      <button v-if="pausedCount > 0" type="button" class="att-row" @click="emit('open-paused')">
        <span class="att-copy">
          <span class="att-type">停课待复课</span>
          <span class="att-title">暂停学生及待复课课次</span>
        </span>
        <span class="att-value">{{ pausedCount }} 人 <el-icon :size="13"><ArrowRight /></el-icon></span>
      </button>

      <p v-if="hiddenTotal > 0" class="att-more">
        另有 {{ hiddenTotal }} 项，进入月度明细逐一处理
        <button v-if="pendingCount > shownPending.length" type="button" class="att-more-link" @click="emit('open-month')">
          查看本月
        </button>
        <button v-if="missedCount > shownMissed.length" type="button" class="att-more-link" @click="emit('open-missed')">
          查看{{ missedMonthLabel }}漏点
        </button>
      </p>
    </div>

    <div v-else class="att-empty">
      <template v-if="loading">
        <p>正在核对待处理…</p>
        <span>稍候显示最新结果</span>
      </template>
      <template v-else>
        <span class="att-empty-mark">✓</span>
        <p>今天的待处理已清空</p>
        <span>没有漏记、漏点、历史遗留、顺延待补、停课待复课或未处理的退款</span>
      </template>
    </div>
  </section>
</template>

<style scoped>
.att-card {
  border: 1px solid var(--wbv-line);
  border-radius: 8px;
  background: var(--wbv-panel);
  overflow: hidden;
}
.att-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 16px 18px 12px;
}
.att-head h2 {
  margin: 0;
  color: var(--wbv-text);
  font-size: var(--wbv-font-base);
  font-weight: 650;
}
.att-count {
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-sm);
}
.att-list {
  display: flex;
  flex-direction: column;
}
.att-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding: 11px 18px;
  border: 0;
  border-top: 1px solid var(--wbv-line-soft);
  background: transparent;
  color: inherit;
  cursor: pointer;
  text-align: left;
  transition: background 0.15s;
}
.att-row:hover {
  background: var(--wbv-surface);
}
.att-row:focus-visible {
  outline: 2px solid var(--el-color-primary-light-7);
  outline-offset: -2px;
}
.att-copy {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 4px;
}
.att-type {
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  line-height: 1.2;
}
.att-title {
  overflow: hidden;
  color: var(--wbv-text);
  font-size: var(--wbv-font-sm);
  line-height: 1.3;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.att-value {
  display: inline-flex;
  flex: 0 0 auto;
  align-items: center;
  gap: 2px;
  color: var(--wbv-accent);
  font-size: var(--wbv-font-sm);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.att-more {
  margin: 0;
  padding: 11px 18px 12px;
  border-top: 1px solid var(--wbv-line-soft);
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  line-height: 1.5;
}
.att-more-link {
  padding: 0 2px;
  border: 0;
  background: transparent;
  color: var(--wbv-accent);
  font: inherit;
  cursor: pointer;
}
.att-empty {
  display: flex;
  align-items: center;
  flex-direction: column;
  gap: 4px;
  padding: 22px 18px 26px;
  border-top: 1px solid var(--wbv-line-soft);
  text-align: center;
}
.att-empty-mark {
  display: inline-grid;
  width: 26px;
  height: 26px;
  margin-bottom: 3px;
  place-items: center;
  border: 1px solid var(--el-color-success-light-7);
  border-radius: 50%;
  color: var(--el-color-success);
  font-size: var(--wbv-font-sm);
}
.att-empty p {
  margin: 0;
  color: var(--wbv-text);
  font-size: var(--wbv-font-sm);
}
.att-empty > span:last-child {
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
}
</style>
