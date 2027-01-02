<script setup lang="ts">
import { computed } from 'vue'
import { Avatar, UserFilled } from '@element-plus/icons-vue'

/**
 * 按角色渲染的默认头像：教师用人物图标，学生用头像图标。
 * 颜色取自主题变量，不依赖姓名首字，也不要求上传图片。
 */
const props = withDefaults(
  defineProps<{
    role: 'TEACHER' | 'STUDENT'
    size?: number
    name?: string
  }>(),
  { size: 24, name: '' },
)

const icon = computed(() => (props.role === 'TEACHER' ? UserFilled : Avatar))
const roleClass = computed(() => `role-avatar--${props.role.toLowerCase()}`)
const ariaLabel = computed(() => {
  const label = props.name?.trim()
  if (label) return `${label}的头像`
  return props.role === 'TEACHER' ? '教师默认头像' : '学生默认头像'
})
</script>

<template>
  <el-avatar class="role-avatar" :class="roleClass" :size="size" :aria-label="ariaLabel">
    <el-icon class="role-avatar-icon"><component :is="icon" /></el-icon>
  </el-avatar>
</template>

<style scoped>
.role-avatar {
  flex: 0 0 auto;
}
.role-avatar--teacher {
  --el-avatar-bg-color: var(--el-color-primary-light-8);
  --el-avatar-text-color: var(--el-color-primary);
}
.role-avatar--student {
  --el-avatar-bg-color: var(--el-color-primary);
  --el-avatar-text-color: var(--el-color-white);
}
.role-avatar-icon {
  font-size: calc(var(--el-avatar-size, 24px) * 0.62);
}
</style>
