<script setup lang="ts">
/** 课次状态操作：全系统同一顺序、同一文案，今日课表 / 月度明细 / 漏点列表共用。 */
/** emphasized 仅用于今日课表这类主操作场景，动作、顺序与文案保持不变。 */
withDefaults(defineProps<{ operable: boolean; emphasized?: boolean }>(), { emphasized: false })

const emit = defineEmits<{
  (e: 'complete'): void
  (e: 'partial'): void
  (e: 'leave'): void
}>()
</script>

<template>
  <span v-if="operable" class="lesson-action-buttons">
    <el-button
      :link="!emphasized"
      type="primary"
      :size="emphasized ? 'small' : undefined"
      @click="emit('complete')"
    >
      完成
    </el-button>
    <el-button
      :link="!emphasized"
      :plain="emphasized"
      :size="emphasized ? 'small' : undefined"
      @click="emit('partial')"
    >
      部分上课
    </el-button>
    <el-button link @click="emit('leave')">请假</el-button>
  </span>
</template>

<style scoped>
.lesson-action-buttons {
  display: inline-flex;
  flex-wrap: nowrap;
  align-items: center;
  gap: 2px;
  white-space: nowrap;
}
</style>
