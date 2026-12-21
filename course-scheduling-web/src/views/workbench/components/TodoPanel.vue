<script setup lang="ts">
import { computed } from 'vue'
import type { RefundPendingVO } from '@/types/billing'
import { currentMonth, monthLabel, prevMonth } from '@/utils/date'
import { formatMinutes } from '@/utils/duration'
import { formatYuan } from '@/utils/money'

/** 待办（frontend-design §4.9.4）：上月漏点入口 + 未挂账退款 PENDING 列表。 */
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
const missedLinkText = computed(() => (props.missedCount === 0 ? '查看' : '查看并补点'))
</script>

<template>
  <div class="panel">
    <div class="panel-head br">
      <div class="panel-title-wrap">
        <span class="panel-title">待办</span>
        <span class="panel-sub">上月漏点补点与未挂账退款处理</span>
      </div>
    </div>
    <div v-loading="loading">
      <div class="todo-sec">
        <div class="todo-title">
          <span>上月漏点</span>
          <span class="todo-count num">{{ missedCount }} 节</span>
        </div>
        <div class="todo-item">
          <div class="todo-meta">{{ missedLabel }} 待上课未点状态的课次</div>
          <div class="todo-ops">
            <el-button link type="primary" size="small" class="link-btn" @click="emit('open-missed')">
              {{ missedLinkText }}
            </el-button>
          </div>
        </div>
      </div>
      <div class="todo-sec">
        <div class="todo-title">
          <span>未挂账退款</span>
          <span class="todo-count num">{{ todos.length }} 笔待处理</span>
        </div>
        <template v-if="todos.length > 0">
          <div v-for="todo in todos" :key="todo.id" class="todo-item">
            <div class="todo-line">
              <span>{{ todo.studentName }} · {{ todo.subjectName }}</span>
              <span class="num">{{ formatYuan(todo.amount) }}</span>
            </div>
            <div class="todo-meta">
              来源 {{ monthLabel(todo.sourceMonth) }} · {{ todo.sourceLessonDate ?? '—' }} · 少上
              {{ formatMinutes(todo.shortMinutes) }} / 计划 {{ formatMinutes(todo.plannedMinutes) }}
            </div>
            <div class="todo-ops">
              <el-button link type="primary" size="small" class="link-btn" @click="emit('transfer', todo)">
                已转账
              </el-button>
            </div>
          </div>
        </template>
        <div v-else class="empty-line">暂无待处理的未挂账退款</div>
      </div>
    </div>
  </div>
</template>
