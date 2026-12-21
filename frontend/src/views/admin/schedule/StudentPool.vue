<script setup lang="ts">
import { computed, ref } from 'vue'
import { Search } from '@element-plus/icons-vue'
import type { ScheduleStudentVO } from '@/types/schedule'

/** 左侧学生面板（frontend-design §4.6.4）：本地过滤，整块为取消区 */
const props = defineProps<{ students: ScheduleStudentVO[] }>()

const emit = defineEmits<{
  (e: 'student-drag-start', ev: DragEvent, student: ScheduleStudentVO): void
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
      <el-input v-model="poolKw" size="small" placeholder="搜索学生" clearable maxlength="20">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
    </div>
    <div class="side-body">
      <div
        v-for="student in filtered"
        :key="student.id"
        class="pool-chip"
        draggable="true"
        @dragstart="emit('student-drag-start', $event, student)"
        @dragend="emit('drag-end')"
      >
        <span>{{ student.name }}</span>
        <span class="sub">{{ student.grade }}</span>
      </div>
      <div v-if="!filtered.length" class="muted" style="font-size: 12px; padding: 4px 2px">没有符合条件的在读学生</div>
    </div>
    <div class="side-tip">拖入右侧格子排课；把课次拖回左侧取消</div>
  </div>
</template>
