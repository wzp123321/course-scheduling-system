<script setup lang="ts">
import { formatOperationExtra } from '@/utils/oplog'
import type { OperationLogVO } from '@/types/common'

/**
 * 操作记录时间线（frontend-design §3.6.4）：
 * el-timeline 渲染 OperationLogVO[]（倒序由后端保证）——
 * 动作 + 对象类型、原状态 → 新状态、extra 摘要、备注、图片缩略图（可预览）、操作人 · 来源端、时间；空态兜底。
 */
withDefaults(
  defineProps<{
    logs: OperationLogVO[]
    loading?: boolean
    emptyText?: string
  }>(),
  {
    loading: false,
    emptyText: '暂无操作记录',
  },
)

/** 状态变化行：原状态 → 新状态（两者均空返回空串，不渲染） */
const statusLine = (log: OperationLogVO): string => {
  if (!log.fromStatusLabel && !log.toStatusLabel) return ''
  return `${log.fromStatusLabel ?? '—'} → ${log.toStatusLabel ?? '—'}`
};

const attachmentsOf = (log: OperationLogVO): OperationLogVO['attachments'] => {
  return log.attachments ?? []
};

const previewList = (log: OperationLogVO): string[] => {
  return attachmentsOf(log).map((item) => item.url)
};
</script>

<template>
  <div class="op-timeline" v-loading="loading">
    <el-timeline v-if="logs.length > 0">
      <el-timeline-item v-for="log in logs" :key="log.id" :timestamp="log.createdAt" placement="top">
        <div class="log-title">
          {{ log.actionLabel }}
          <span v-if="log.objectTypeLabel" class="muted op-log-object">{{ log.objectTypeLabel }}</span>
        </div>
        <div v-if="statusLine(log)" class="log-desc">{{ statusLine(log) }}</div>
        <div v-if="formatOperationExtra(log)" class="log-desc">{{ formatOperationExtra(log) }}</div>
        <div v-if="log.remark" class="log-desc">备注：{{ log.remark }}</div>
        <div v-if="attachmentsOf(log).length > 0" class="op-log-images">
          <el-image
            v-for="(att, i) in attachmentsOf(log)"
            :key="att.id"
            :src="att.url"
            fit="cover"
            class="op-log-img"
            :preview-src-list="previewList(log)"
            :initial-index="i"
            preview-teleported
          />
        </div>
        <div class="log-meta">{{ log.actorName }} · {{ log.sourceClientLabel }}</div>
      </el-timeline-item>
    </el-timeline>
    <div v-else-if="!loading" class="empty-line">{{ emptyText }}</div>
  </div>
</template>

<style scoped>
.op-timeline {
  min-height: 48px;
}
.op-log-object {
  font-weight: 400;
  font-size: 12px;
  margin-left: 4px;
}
.op-log-images {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 4px;
}
.op-log-img {
  width: 40px;
  height: 40px;
  border-radius: 3px;
  border: 1px solid var(--el-border-color-light);
  cursor: pointer;
  flex-shrink: 0;
}
</style>
