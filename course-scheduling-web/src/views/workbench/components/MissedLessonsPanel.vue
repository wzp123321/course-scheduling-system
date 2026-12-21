<script setup lang="ts">
import { computed } from 'vue'
import StatusTag from '@/components/StatusTag.vue'
import type { WorkbenchLessonVO, WorkbenchMissedLessonsVO } from '@/types/workbench'
import { monthLabel } from '@/utils/date'
import { formatSlotRange } from '@/utils/time'

/** 上月漏点（frontend-design §4.9.6）：服务端对上月 PENDING 放行补点，补点后不再出现在列表。 */
const props = defineProps<{
  data: WorkbenchMissedLessonsVO | null
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'complete', lesson: WorkbenchLessonVO): void
  (e: 'partial', lesson: WorkbenchLessonVO): void
  (e: 'leave', lesson: WorkbenchLessonVO): void
}>()

const lessons = computed<WorkbenchLessonVO[]>(() => props.data?.lessons ?? [])
const tipText = computed(
  () =>
    `${monthLabel(props.data?.month)} 待上课、未点状态的课次；可补点完成 / 部分上课 / 请假，补点后不再出现在此列表。`,
)
</script>

<template>
  <div class="panel">
    <div class="panel-head br">
      <div class="panel-title-wrap">
        <span class="panel-title">上月漏点</span>
        <span class="panel-sub">共 {{ data?.total ?? 0 }} 节 · 补点后不再出现在此列表</span>
      </div>
    </div>
    <div class="missed-tip-wrap">
      <div class="task-tip">{{ tipText }}</div>
    </div>
    <el-table :data="lessons" v-loading="loading" empty-text="上月没有漏点的课次" row-key="lessonId" size="small">
      <el-table-column label="日期" min-width="104">
        <template #default="{ row }"><span class="num">{{ row.lessonDate }}</span></template>
      </el-table-column>
      <el-table-column label="时段" min-width="116">
        <template #default="{ row }">
          <span class="num">{{ formatSlotRange(row.slotStart, row.slotEnd) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="学生" min-width="130">
        <template #default="{ row }">
          <span>{{ row.studentName }}</span>
          <el-tag v-if="row.isMakeup" size="small" type="warning" effect="plain">顺延</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="学科" min-width="90" prop="subjectName" />
      <el-table-column label="状态" min-width="100">
        <template #default="{ row }">
          <StatusTag kind="lesson" :code="row.status" :label="row.statusLabel" :paused="row.pausedPending" />
        </template>
      </el-table-column>
      <el-table-column label="操作" min-width="180">
        <template #default="{ row }">
          <div class="op-links">
            <template v-if="row.operable">
              <el-button link type="primary" size="small" class="link-btn" @click="emit('complete', row)">完成</el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" size="small" class="link-btn" @click="emit('partial', row)">部分上课</el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" size="small" class="link-btn" @click="emit('leave', row)">请假</el-button>
            </template>
            <span v-else class="muted">—</span>
          </div>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<style scoped>
.missed-tip-wrap {
  padding: 0 16px 12px;
}
</style>
