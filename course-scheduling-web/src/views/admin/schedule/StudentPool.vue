<script setup lang="ts">
import { computed, ref } from 'vue'
import { Search } from '@element-plus/icons-vue'
import type { ScheduleStudentVO } from '@/types/schedule'
import { formatYuan } from '@/utils/money'

/** 左侧学生面板（frontend-design §4.6.4）：本地过滤，整块为取消区 */
const props = defineProps<{ students: ScheduleStudentVO[]; pickedKey?: string }>()

const emit = defineEmits<{
  (e: 'student-drag-start', ev: DragEvent, student: ScheduleStudentVO): void
  (e: 'student-pick', student: ScheduleStudentVO): void
  (e: 'drag-end'): void
  (e: 'cancel-drop'): void
}>()

const poolKw = ref('')
const filtered = computed(() => {
  const kw = poolKw.value.trim()
  if (!kw) return props.students
  return props.students.filter((s) => s.name.includes(kw))
})
</script>

<template>
  <div class="side-panel" @dragover.prevent @drop.stop.prevent="emit('cancel-drop')">
    <div class="side-head">
      <span>学生</span>
      <span class="cnt">{{ filtered.length }} 人</span>
    </div>
    <div class="side-search">
      <el-input v-model="poolKw" placeholder="搜索学生" clearable maxlength="20">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
    </div>
    <div class="side-body">
      <div
        v-for="student in filtered"
        :key="student.id"
        class="pool-chip"
        :class="{ picked: pickedKey === `student:${student.id}` }"
        draggable="true"
        :title="`点击选中后点击格子排入，也可直接拖拽：${formatYuan(student.unitPrice)}/节`"
        @dragstart="emit('student-drag-start', $event, student)"
        @dragend="emit('drag-end')"
        @click="emit('student-pick', student)"
      >
        <span class="pool-main">
          <span>{{ student.name }}</span>
          <span class="sub">{{ student.gradeLabel }}</span>
        </span>
        <span class="sub price">{{ formatYuan(student.unitPrice) }}/节</span>
      </div>
      <div v-if="!filtered.length" class="muted" style="font-size: 12px; padding: 4px 2px">没有符合条件的在读学生</div>
    </div>
  </div>
</template>

<style scoped>
.pool-main {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  min-width: 0;
}
.pool-main > span:first-child {
  overflow: hidden;
  text-overflow: ellipsis;
}
.price {
  margin-left: auto;
  color: var(--el-text-color-secondary);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.pool-chip.picked {
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
}
</style>
