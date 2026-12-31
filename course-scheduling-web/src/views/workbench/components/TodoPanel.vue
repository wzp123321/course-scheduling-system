<script setup lang="ts">
import { computed, ref } from "vue";
import { ArrowRight } from "@element-plus/icons-vue";
import type { RefundPendingVO } from "@/types/billing";
import { currentMonth, monthLabel, prevMonth } from "@/utils/date";
import { formatMinutes } from "@/utils/duration";
import { formatYuan } from "@/utils/money";

/** 待办：上月漏点入口 + 未挂账退款 PENDING 列表。 */
const props = defineProps<{
  todos: RefundPendingVO[];
  missedCount: number;
  missedMonth?: string;
  loading: boolean;
}>();

const emit = defineEmits<{
  (e: "open-missed"): void;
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
      <span class="panel-title">待办清单</span>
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
  font-size: var(--wbv-font-sm);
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
.missed-banner {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid var(--el-color-primary-light-8);
  border-radius: 6px;
  background: var(--el-color-primary-light-9);
  text-align: left;
  cursor: pointer;
  transition: border-color 0.15s, transform 0.15s;
}
.missed-banner:hover {
  border-color: var(--el-color-primary-light-5);
  transform: translateY(-1px);
}
.missed-label {
  display: block;
  font-size: var(--wbv-font-sm);
  color: var(--el-text-color-regular);
}
.missed-banner strong {
  display: block;
  font-size: var(--wbv-font-xxl);
  color: var(--el-color-primary);
  line-height: 1.3;
  margin-top: 2px;
}
.missed-banner small {
  font-size: var(--wbv-font-sm);
  font-weight: 400;
  color: var(--el-text-color-secondary);
  margin-left: 2px;
}
.missed-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: var(--wbv-font-xs);
  color: var(--el-color-primary);
  font-weight: 500;
  white-space: nowrap;
  flex-shrink: 0;
}
.todo-sec-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--wbv-font-sm);
  font-weight: 600;
  color: var(--el-text-color-primary);
  margin: 14px 0 4px;
}
.todo-count {
  font-size: var(--wbv-font-sm);
  font-weight: 400;
  color: var(--el-text-color-secondary);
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
  font-size: var(--wbv-font-sm);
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
  font-size: var(--wbv-font-sm);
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
