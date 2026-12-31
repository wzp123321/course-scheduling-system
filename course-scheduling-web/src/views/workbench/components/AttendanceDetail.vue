<script setup lang="ts">
import { computed } from 'vue'
import type { RouteLocationRaw } from 'vue-router'
import type { AttendanceLessonVO } from '@/types/workbench'
import { formatMinutes } from '@/utils/duration'

const props = defineProps<{ item: AttendanceLessonVO; trails?: AttendanceLessonVO[] }>()

const l = computed(() => props.item.lesson)
const month = computed(() => l.value.lessonDate?.slice(0, 7) ?? undefined)
const reasonText = computed(() => {
  const r = props.item.reason
  if (r.state === 'STRUCTURED') return r.detail || ''
  if (r.state === 'LEGACY') return r.detail || ''
  return ''
})
const lessonLink = computed<RouteLocationRaw>(() => ({
  path: '/admin/lessons',
  query: { month: month.value, studentId: String(l.value.studentId) },
}))
const scheduleLink = computed<RouteLocationRaw>(() => ({
  path: '/admin/schedule',
  query: { month: month.value, studentId: String(l.value.studentId) },
}))
const correctionLink = computed<RouteLocationRaw>(() => ({
  path: '/admin/lessons',
  query: { intent: 'correct', lessonId: String(l.value.id) },
}))
const canCorrect = computed(
  () => l.value.lessonDate !== null && ['COMPLETED', 'PARTIAL', 'LEAVE'].includes(l.value.status),
)
const timeText = computed(() => `${l.value.lessonDate ?? '—'} ${l.value.slotName || ''} ${l.value.slotStart || ''}-${l.value.slotEnd || ''}`.trim())
</script>

<template>
  <div class="attendance-detail">
    <div class="attendance-detail-head">
      <strong>{{ l.studentName }}</strong>
      <span>{{ l.subjectName }}</span>
      <span v-if="l.isMakeup" class="attendance-makeup-badge">顺延</span>
    </div>
    <div class="attendance-detail-meta">{{ timeText }} · {{ l.statusLabel }}</div>
    <div v-if="l.status === 'COMPLETED' || l.status === 'PARTIAL'" class="attendance-detail-meta">
      计划 {{ formatMinutes(l.plannedMinutes) }} · 实上 {{ formatMinutes(l.actualMinutes ?? 0) }} · 少上
      {{ formatMinutes(l.shortMinutes ?? 0) }}
    </div>
    <div v-if="item.originalDate" class="attendance-detail-meta">原日期：{{ item.originalDate }}</div>
    <div v-else-if="l.originType === 'DEFER' || l.originType === 'MAKEUP'" class="attendance-detail-meta">
      原日期未知（历史记录未保留）
    </div>
    <div v-if="item.makeup" class="attendance-detail-meta">
      补课安排：
      {{ item.makeup.lessonDate }} {{ item.makeup.slotName }} {{ item.makeup.slotStart }}-{{ item.makeup.slotEnd }} ·
      {{ item.makeup.status === 'COMPLETED' || item.makeup.status === 'PARTIAL' ? '已补' : '已排待上' }}
    </div>
    <div v-if="item.reason.state !== 'NONE'" class="attendance-reason">
      <div class="attendance-reason-title">
        <span v-if="item.reason.state === 'STRUCTURED'">{{ item.reason.typeLabel || item.reason.type }} · {{ reasonText }}</span>
        <span v-else-if="item.reason.state === 'LEGACY'">未分类历史说明 · {{ reasonText }}</span>
        <span v-else>未填写原因</span>
      </div>
      <div v-if="item.reason.attachments.length" class="attendance-reason-images">
        <el-image
          v-for="(image, index) in item.reason.attachments"
          :key="image.id"
          :src="image.url"
          :preview-src-list="item.reason.attachments.map((a) => a.url)"
          :initial-index="index"
          :preview-teleported="true"
          fit="cover"
          class="attendance-reason-image"
        />
      </div>
      <div v-else class="attendance-reason-noimage">无图片</div>
    </div>
    <div class="attendance-detail-meta">
      最近操作：{{ item.actionLabel || '—' }} · {{ item.actorName || '—' }} · {{ item.operatedAt || '时间未知' }}
    </div>
    <div v-if="l.remark" class="attendance-detail-meta">备注：{{ l.remark }}</div>
    <div v-if="trails && trails.length" class="attendance-trails">
      <div class="attendance-trails-title">同格留痕（{{ trails.length }}）</div>
      <div v-for="trail in trails" :key="trail.lesson.id" class="attendance-trail-row">
        <div>{{ trail.lesson.studentName }} {{ trail.lesson.subjectName }} · {{ trail.lesson.statusLabel }}</div>
        <div class="attendance-detail-meta">
          {{ trail.actionLabel || '—' }} · {{ trail.actorName || '—' }} · {{ trail.operatedAt || '时间未知' }}
        </div>
        <div v-if="trail.lesson.remark" class="attendance-detail-meta">备注：{{ trail.lesson.remark }}</div>
      </div>
    </div>
    <div class="attendance-detail-links">
      <router-link v-if="month" :to="lessonLink">课次管理</router-link>
      <router-link v-if="month" :to="scheduleLink">排课</router-link>
      <router-link v-if="canCorrect" :to="correctionLink">后台纠错</router-link>
    </div>
  </div>
</template>

<style scoped>
.attendance-detail {
  font-size: var(--wbv-font-base);
  line-height: 1.65;
  color: var(--el-text-color-primary);
}
.attendance-detail-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: var(--wbv-font-base);
  margin-bottom: 4px;
}
.attendance-detail-meta {
  color: var(--el-text-color-regular);
  word-break: break-word;
}
.attendance-reason {
  margin: 8px 0;
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--el-color-warning-light-9);
}
.attendance-reason-title {
  color: var(--el-color-warning-dark-2);
  white-space: pre-wrap;
  word-break: break-word;
}
.attendance-reason-images {
  display: flex;
  gap: 6px;
  margin-top: 6px;
  flex-wrap: wrap;
}
.attendance-reason-image {
  width: 56px;
  height: 56px;
  border-radius: 4px;
  border: 1px solid var(--el-color-warning-light-5);
}
.attendance-reason-noimage {
  margin-top: 4px;
  color: var(--el-text-color-secondary);
  font-size: var(--wbv-font-sm);
}
.attendance-trails {
  margin: 8px 0;
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
}
.attendance-trails-title {
  font-weight: 600;
  margin-bottom: 4px;
}
.attendance-trail-row {
  padding: 4px 0;
  border-top: 1px dashed var(--el-border-color);
}
.attendance-trail-row:first-of-type {
  border-top: none;
}
.attendance-detail-links {
  display: flex;
  gap: 12px;
  margin-top: 8px;
  flex-wrap: wrap;
}
.attendance-detail-links a {
  color: var(--el-color-primary);
  text-decoration: none;
}
.attendance-detail-links a:hover {
  text-decoration: underline;
}
</style>
