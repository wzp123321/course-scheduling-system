<script setup lang="ts">
import { computed, ref } from "vue";
import { ArrowRight } from "@element-plus/icons-vue";
import type { RefundPendingVO } from "@/types/billing";
import { monthLabel } from "@/utils/date";
import { formatMinutes } from "@/utils/duration";
import { formatYuan } from "@/utils/money";

/** 待办：未挂账退款 PENDING 列表。 */
defineProps<{
  todos: RefundPendingVO[];
  loading: boolean;
}>();

const emit = defineEmits<{
  (e: "transfer", todo: RefundPendingVO): void;
}>();

const VISIBLE_LIMIT = 3;
const expanded = ref(false);

const visibleTodos = computed(() =>
  expanded.value ? props.todos : props.todos.slice(0, VISIBLE_LIMIT),
);
const hiddenCount = computed(() =>
  Math.max(0, props.todos.length - VISIBLE_LIMIT),
);

const missedLabel = computed(() =>
  monthLabel(props.missedMonth ?? prevMonth(currentMonth())),
);
const missedLinkText = computed(() =>
  props.missedCount === 0 ? "查看" : "去补点",
);
</script>

<template>
  <div class="panel todo-card">
    <div class="panel-head br">
      <div class="panel-title-wrap">
        <span class="panel-title">待办清单</span>
        <span class="panel-sub">未挂账退款</span>
      </div>
      <span class="todo-total num">{{ todos.length }} 笔</span>
    </div>
    <div v-loading="loading" class="todo-body">
      <template v-if="todos.length > 0">
        <div class="todo-list">
          <div v-for="todo in visibleTodos" :key="todo.id" class="todo-row">
            <div class="todo-row-top">
              <span class="todo-name"
                >{{ todo.studentName }} · {{ todo.subjectName }}</span
              >
              <span class="todo-amount num">{{ formatYuan(todo.amount) }}</span>
            </div>
            <div class="todo-meta">
              {{ monthLabel(todo.sourceMonth) }} ·
              {{ todo.sourceLessonDate ?? "—" }} · 少上
              {{ formatMinutes(todo.shortMinutes) }}
            </div>
            <el-button
              link
              type="primary"
              class="link-btn todo-op"
              @click="emit('transfer', todo)"
            >
              已转账
            </el-button>
          </div>
        </div>
        <div v-if="hiddenCount > 0" class="todo-more">
          <el-button link type="primary" @click="expanded = !expanded">
            {{ expanded ? "收起" : `还有 ${hiddenCount} 项` }}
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
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color);
  padding: 1px 8px;
  border-radius: 10px;
}
.todo-card {
  height: 100%;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.todo-card > .panel-head {
  flex-shrink: 0;
}
.todo-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 12px 16px 14px;
}
.todo-row {
  padding: 10px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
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
  color: var(--el-text-color-primary);
  font-weight: 500;
}
.todo-amount {
  color: var(--el-color-danger);
  font-weight: 600;
}
.todo-meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 2px;
}
.todo-op {
  margin-top: 4px;
}
.todo-more {
  padding-top: 4px;
}
</style>
