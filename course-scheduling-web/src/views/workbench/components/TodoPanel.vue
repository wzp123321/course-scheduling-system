<script setup lang="ts">
import { computed } from 'vue'
import { ArrowRight } from '@element-plus/icons-vue'
import type { RefundPendingVO } from '@/types/billing'
import { currentMonth, monthLabel, prevMonth } from '@/utils/date'
import { formatMinutes } from '@/utils/duration'
import { formatYuan } from '@/utils/money'

/** 待办：上月漏点入口 + 未挂账退款 PENDING 列表。 */
const props = defineProps<{
  todos: RefundPendingVO[]
  missedCount: number
  missedMonth?: string
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'open-missed'): void
  (e: 'transfer', todo: RefundPendingVO): void
}>()

const missedLabel = computed(() => monthLabel(props.missedMonth ?? prevMonth(currentMonth())))
const missedLinkText = computed(() => (props.missedCount === 0 ? '查看' : '去补点'))
</script>

<template>
  <div class="panel todo-card">
    <div class="panel-head br">
      <div class="panel-title-wrap">
        <span class="panel-title">待办清单</span>
        <span class="panel-sub">漏点补点与未挂账退款</span>
      </div>
      <span class="todo-total num">{{ todos.length + missedCount }}</span>
    </div>
    <div v-loading="loading" class="todo-body">
      <button type="button" class="missed-banner" @click="emit('open-missed')">
        <div>
          <span class="missed-label">{{ missedLabel }} · 上月漏点</span>
          <strong class="num">{{ missedCount }} <small>节待补点</small></strong>
        </div>
        <span class="missed-link">{{ missedLinkText }} <el-icon><ArrowRight /></el-icon></span>
      </button>

      <div class="todo-sec-title">
        <span>未挂账退款</span>
        <span class="todo-count num">{{ todos.length }} 笔</span>
      </div>
      <template v-if="todos.length > 0">
        <div v-for="todo in todos" :key="todo.id" class="todo-row">
          <div class="todo-row-top">
            <span class="todo-name">{{ todo.studentName }} · {{ todo.subjectName }}</span>
            <span class="todo-amount num">{{ formatYuan(todo.amount) }}</span>
          </div>
          <div class="todo-meta">
            {{ monthLabel(todo.sourceMonth) }} · {{ todo.sourceLessonDate ?? '—' }} · 少上
            {{ formatMinutes(todo.shortMinutes) }}
          </div>
          <el-button link type="primary" class="link-btn todo-op" @click="emit('transfer', todo)">
            已转账
          </el-button>
        </div>
      </template>
      <div v-else class="empty-line">暂无待处理的未挂账退款</div>
    </div>
  </div>
</template>

<style scoped>
.todo-total {
  margin-left: auto;
  font-size: 12px;
  color: #86909c;
  background: #f2f3f5;
  padding: 1px 8px;
  border-radius: 10px;
}
.todo-body {
  padding: 12px 16px 14px;
}
.missed-banner {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid #d5e0fa;
  border-radius: 6px;
  background: linear-gradient(90deg, #f2f6ff, #f8faff);
  text-align: left;
  cursor: pointer;
  transition: border-color 0.15s, transform 0.15s;
}
.missed-banner:hover {
  border-color: #8fb0f7;
  transform: translateY(-1px);
}
.missed-label {
  display: block;
  font-size: 12px;
  color: #4e5969;
}
.missed-banner strong {
  display: block;
  font-size: 22px;
  color: #2b62e6;
  line-height: 1.3;
  margin-top: 2px;
}
.missed-banner small {
  font-size: 12px;
  font-weight: 400;
  color: #86909c;
  margin-left: 2px;
}
.missed-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12.5px;
  color: #2b62e6;
  font-weight: 500;
  white-space: nowrap;
  flex-shrink: 0;
}
.todo-sec-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  font-weight: 600;
  color: #1d2129;
  margin: 14px 0 4px;
}
.todo-count {
  font-size: 12px;
  font-weight: 400;
  color: #86909c;
}
.todo-row {
  padding: 10px 0;
  border-bottom: 1px solid #f0f1f3;
}
.todo-row:last-child {
  border-bottom: none;
  padding-bottom: 0;
}
.todo-row-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 13px;
}
.todo-name {
  color: #1d2129;
  font-weight: 500;
}
.todo-amount {
  color: #d03050;
  font-weight: 600;
}
.todo-meta {
  font-size: 12px;
  color: #86909c;
  margin-top: 2px;
}
.todo-op {
  margin-top: 4px;
}
</style>
