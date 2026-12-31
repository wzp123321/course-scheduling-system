<script setup lang="ts">
/**
 * 驾驶舱 · 今日课表时间轴（主轴光流 + 节点涟漪 + 状态 pill）。
 * 只读呈现：点击整行跳转到「今日课程」视图完成上课办理，不在驾驶舱内嵌操作弹窗。
 */
import { computed } from 'vue'
import type { WorkbenchLessonVO } from '@/types/workbench'
import { weekdayLabel } from '@/utils/date'

const props = defineProps<{ lessons: WorkbenchLessonVO[]; date: string; loading?: boolean }>()

const emit = defineEmits<{ (e: 'open-today'): void }>()

const dateLabel = computed(() => {
  if (!props.date) return ''
  const d = new Date(props.date.replace(/-/g, '/'))
  if (Number.isNaN(d.getTime())) return props.date
  return `${d.getMonth() + 1} 月 ${d.getDate()} 日 · ${weekdayLabel(props.date)}`
})

/** 状态 → pill 语义色（与业务状态色一致：待上课蓝 / 已完成绿 / 部分上课橙 / 顺延红 / 暂停灰） */
function statusClass(lesson: WorkbenchLessonVO): string {
  const s = lesson.status
  if (s === 'COMPLETED') return 'success'
  if (s === 'PARTIAL') return 'warning'
  if (s === 'POSTPONED' || s === 'MAKEUP_PENDING') return 'danger'
  if (lesson.pausedPending) return ''
  return 'primary'
}

function onOpen(): void {
  emit('open-today')
}
</script>

<template>
  <div class="tl m-in" :class="{ 'tl-empty-wrap': !lessons.length }">
    <div v-if="loading" class="tl-empty">加载中…</div>
    <div v-else-if="!lessons.length" class="tl-empty">
      今日暂无课次
      <button type="button" class="tl-link" @click="onOpen">去排课</button>
    </div>
    <div v-else class="tl-list m-stagger">
      <div v-for="lesson in lessons" :key="lesson.lessonId" class="tl-row" @click="onOpen">
        <div class="tl-time num">{{ lesson.slotStart.slice(0, 5) }}</div>
        <div class="tl-axis">
          <span class="tl-node" :class="{ 'tl-node-live': lesson.status === 'PENDING' }"></span>
        </div>
        <div class="tl-main">
          <div class="tl-top">
            <span class="tl-name">{{ lesson.studentName }}</span>
            <span class="tl-sub">{{ lesson.subjectName }} · {{ lesson.slotName }}</span>
            <span v-if="lesson.isMakeup" class="tl-tag">顺延</span>
          </div>
          <span class="status-pill" :class="statusClass(lesson)">
            <span class="pill-dot m-dot"></span>
            {{ lesson.statusLabel }}
          </span>
        </div>
      </div>
    </div>
    <div v-if="lessons.length" class="tl-foot">
      <span class="tl-date">{{ dateLabel }}</span>
      <button type="button" class="tl-link" @click="onOpen">进入今日课程办理 →</button>
    </div>
  </div>
</template>

<style scoped>
.tl {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.tl-empty-wrap {
  min-height: 160px;
  justify-content: center;
}
.tl-empty {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  text-align: center;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
}
.tl-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.tl-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 10px 7px 2px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.15s ease;
}
.tl-row:hover {
  background: var(--el-fill-color-light);
}
.tl-time {
  width: 44px;
  flex-shrink: 0;
  text-align: right;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-secondary);
}
.tl-axis {
  position: relative;
  width: 14px;
  align-self: stretch;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
/* 主轴：贯穿各节点的竖线 + 周期光流 */
.tl-list {
  position: relative;
}
.tl-list::before {
  content: '';
  position: absolute;
  left: 62px;
  top: 10px;
  bottom: 10px;
  width: 1px;
  background: linear-gradient(180deg, var(--el-color-primary-light-7), var(--el-border-color-lighter));
}
.tl-list::after {
  content: '';
  position: absolute;
  left: 61.5px;
  top: 10px;
  width: 2px;
  height: 22%;
  background: linear-gradient(180deg, transparent, var(--css-neon-cyan), transparent);
  animation: m-beam 5s ease-in-out infinite;
  pointer-events: none;
}
.tl-node {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--el-color-primary);
  box-shadow: 0 0 0 2px var(--el-color-primary-light-9);
  z-index: 1;
}
.tl-node-live {
  background: var(--css-neon-cyan);
  box-shadow: 0 0 0 2px rgba(34, 211, 238, 0.25);
  animation: m-ripple 2.8s ease-out infinite;
}
.tl-main {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 1;
  min-width: 0;
}
.tl-top {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex: 1;
  min-width: 0;
}
.tl-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  white-space: nowrap;
}
.tl-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.tl-tag {
  flex-shrink: 0;
  font-size: 10.5px;
  padding: 0 5px;
  line-height: 16px;
  border-radius: 3px;
  border: 1px solid var(--el-color-warning-light-5);
  color: var(--el-color-warning);
}
.tl-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-top: 6px;
  border-top: 1px solid var(--el-border-color-lighter);
}
.tl-date {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.tl-link {
  border: none;
  background: none;
  padding: 0;
  font: inherit;
  font-size: 12.5px;
  color: var(--el-color-primary);
  cursor: pointer;
}
.tl-link:hover {
  color: var(--el-color-primary-dark-2);
}
@media (prefers-reduced-motion: reduce) {
  .tl-list::after,
  .tl-node-live {
    animation: none !important;
  }
}
</style>
