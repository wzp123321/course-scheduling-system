<script setup lang="ts">
/**
 * 驾驶舱 · 待办三层分组：资金（红，置顶）→ 影响收入（橙）→ 排程（蓝/灰）。
 * 数据来自 workbench overview：todos（未挂账退款）+ stats 计数。
 * 点击跳转到对应处理页，不在驾驶舱内直接办理。
 */
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import type { RefundPendingVO } from '@/types/billing'
import type { WorkbenchStatsVO } from '@/types/workbench'
import { formatYuan } from '@/utils/money'

const props = defineProps<{
  todos: RefundPendingVO[]
  stats: WorkbenchStatsVO | null
  loading?: boolean
}>()

const router = useRouter()

/** 三层分组：每层有语义色、层名与条目 */
const groups = computed(() => {
  const s = props.stats
  const result: {
    key: string
    title: string
    tone: 'danger' | 'warning' | 'primary'
    items: { key: string; text: string; meta?: string; to?: string }[]
  }[] = []

  if (props.todos.length) {
    result.push({
      key: 'fund',
      title: '资金待办',
      tone: 'danger',
      items: props.todos.map((t) => ({
        key: `refund-${t.id}`,
        text: `${t.studentName} ${t.statusLabel}`,
        meta: formatYuan(t.amount),
        to: '/admin/refunds',
      })),
    })
  }
  const incomeItems: { key: string; text: string; meta?: string; to?: string }[] = []
  if (s && s.missedCount > 0) {
    incomeItems.push({ key: 'missed', text: `上月漏记 ${s.missedCount} 节`, to: '/workbench?view=missed' })
  }
  if (s && s.legacyPendingCount > 0) {
    incomeItems.push({
      key: 'legacy',
      text: `历史遗留待上课 ${s.legacyPendingCount} 节`,
      to: '/workbench?view=detail-attendance',
    })
  }
  if (incomeItems.length) {
    result.push({ key: 'income', title: '影响收入', tone: 'warning', items: incomeItems })
  }

  const scheduleItems: { key: string; text: string; meta?: string; to?: string }[] = []
  if (s && s.deferredPendingCount > 0) {
    scheduleItems.push({
      key: 'deferred',
      text: `顺延待补 ${s.deferredPendingCount} 节`,
      to: '/workbench?view=detail-attendance',
    })
  }
  if (s && s.pausedStudentCount > 0) {
    scheduleItems.push({ key: 'paused', text: `停课待复课 ${s.pausedStudentCount} 人`, to: '/admin/paused' })
  }
  if (s && s.monthPendingCount > 0) {
    scheduleItems.push({
      key: 'month-pending',
      text: `本月待上课 ${s.monthPendingCount} 节`,
      to: '/workbench?view=today',
    })
  }
  if (scheduleItems.length) {
    result.push({ key: 'schedule', title: '排程', tone: 'primary', items: scheduleItems })
  }
  return result
})

const total = computed(() => groups.value.reduce((acc, g) => acc + g.items.length, 0))

function go(to?: string): void {
  if (to) void router.push(to)
}
</script>

<template>
  <div class="todo m-in">
    <div v-if="loading" class="todo-empty">加载中…</div>
    <div v-else-if="!total" class="todo-all-clear">
      <span class="clear-dot"></span>
      待办已清空，节奏很稳
    </div>
    <div v-else class="todo-groups m-stagger">
      <div v-for="g in groups" :key="g.key" class="todo-group" :class="`tone-${g.tone}`">
        <div class="todo-title">
          <span class="todo-badge"></span>
          {{ g.title }}
          <span class="todo-cnt num">{{ g.items.length }}</span>
        </div>
        <button
          v-for="item in g.items"
          :key="item.key"
          type="button"
          class="todo-item"
          @click="go(item.to)"
        >
          <span class="item-dot"></span>
          <span class="item-text">{{ item.text }}</span>
          <span v-if="item.meta" class="item-meta num">{{ item.meta }}</span>
          <span class="item-arrow">›</span>
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.todo {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.todo-empty,
.todo-all-clear {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 120px;
}
.clear-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--el-color-success);
  box-shadow: 0 0 8px rgba(0, 224, 143, 0.5);
}
.todo-groups {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.todo-title {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 4px;
  letter-spacing: 0.04em;
}
.todo-cnt {
  color: var(--el-text-color-primary);
  font-weight: 600;
}
.todo-badge {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}
.tone-danger .todo-badge {
  color: var(--el-color-danger);
  box-shadow: 0 0 6px rgba(255, 93, 110, 0.55);
}
.tone-warning .todo-badge {
  color: var(--el-color-warning);
  box-shadow: 0 0 6px rgba(255, 176, 32, 0.45);
}
.tone-primary .todo-badge {
  color: var(--el-color-primary);
}
.todo-item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  border: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-lighter);
  border-radius: 8px;
  padding: 8px 10px;
  font: inherit;
  font-size: 13px;
  color: var(--el-text-color-primary);
  cursor: pointer;
  text-align: left;
  transition: border-color 0.15s ease, background 0.15s ease;
}
.todo-item:hover {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-fill-color-light);
}
.tone-danger .todo-item {
  border-left: 2px solid var(--el-color-danger);
}
.tone-warning .todo-item {
  border-left: 2px solid var(--el-color-warning);
}
.tone-primary .todo-item {
  border-left: 2px solid var(--el-color-primary);
}
.item-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--el-text-color-placeholder);
  flex-shrink: 0;
}
.tone-danger .item-dot {
  background: var(--el-color-danger);
  animation: m-dot 2.6s ease-in-out infinite;
}
.tone-warning .item-dot {
  background: var(--el-color-warning);
}
.item-text {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.item-meta {
  color: var(--el-color-danger);
  font-weight: 600;
  flex-shrink: 0;
}
.item-arrow {
  color: var(--el-text-color-placeholder);
  flex-shrink: 0;
}
@media (prefers-reduced-motion: reduce) {
  .tone-danger .item-dot {
    animation: none !important;
  }
}
</style>
