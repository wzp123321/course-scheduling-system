<script setup lang="ts">
import { useRouter } from 'vue-router'
import { ArrowRight, Check } from '@element-plus/icons-vue'
import type { RouteLocationRaw } from 'vue-router'
import type { OnboardingStatusVO } from '@/types/teacher'
import { ONBOARDING_STEPS } from '@/utils/onboarding'
import type { OnboardingStep } from '@/utils/onboarding'

/**
 * 新手上手 4 项清单：完成态图标 + 标题 + 一句短说明 + 直达按钮。
 * 已完成项弱化展示但保留可点；status 为空时按未完成渲染（进度未知）。
 */
const props = defineProps<{ status: OnboardingStatusVO | null }>()
const emit = defineEmits<{ navigate: [to: RouteLocationRaw] }>()
const router = useRouter()

const isDone = (step: OnboardingStep): boolean => {
  return props.status ? props.status[step.doneKey] === true : false
};

const go = (to: RouteLocationRaw): void => {
  void router.push(to)
  emit('navigate', to)
};
</script>

<template>
  <ol class="onboarding-steps">
    <li
      v-for="(step, index) in ONBOARDING_STEPS"
      :key="step.key"
      class="onboarding-item"
      :class="{ 'is-done': isDone(step) }"
      :data-step="step.key"
      :data-done="isDone(step) ? 'true' : 'false'"
    >
      <span class="onboarding-mark" :aria-label="isDone(step) ? '已完成' : `第 ${index + 1} 步`">
        <el-icon v-if="isDone(step)"><Check /></el-icon>
        <template v-else>{{ index + 1 }}</template>
      </span>
      <div class="onboarding-body">
        <div class="onboarding-title">{{ step.title }}</div>
        <div class="onboarding-desc">{{ step.desc }}</div>
      </div>
      <el-button link type="primary" class="onboarding-action" @click="go(step.to)">
        {{ step.action }}<el-icon class="onboarding-action-icon"><ArrowRight /></el-icon>
      </el-button>
    </li>
  </ol>
</template>

<style scoped>
.onboarding-steps {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin: 0;
  padding: 0 16px 16px;
  list-style: none;
}
.onboarding-item {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 8px;
  padding: 12px;
  border: 1px solid var(--el-border-color-light);
  border-radius: var(--css-radius-card);
  background: var(--el-fill-color-light);
}
.onboarding-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  flex: 0 0 24px;
  border: 1px solid var(--el-border-color);
  border-radius: 50%;
  background: var(--el-bg-color);
  color: var(--el-text-color-regular);
  font-size: var(--css-font-sm);
  font-weight: 600;
  line-height: 1;
}
.onboarding-body {
  flex: 1 1 0;
  min-width: 0;
}
.onboarding-title {
  color: var(--el-text-color-primary);
  font-size: var(--css-font-base);
  font-weight: 600;
  line-height: 1.4;
}
.onboarding-desc {
  margin-top: 2px;
  color: var(--el-text-color-secondary);
  font-size: var(--css-font-xs);
  line-height: 1.5;
}
.onboarding-action {
  margin-left: 32px;
  padding: 0;
  height: auto;
  font-size: var(--css-font-sm);
}
.onboarding-action-icon {
  margin-left: 2px;
}
/* 已完成：图标换成功色并弱化文字，按钮保留可点 */
.onboarding-item.is-done {
  background: var(--el-bg-color);
}
.onboarding-item.is-done .onboarding-mark {
  border-color: var(--el-color-success);
  background: var(--el-color-success-light-9);
  color: var(--el-color-success);
}
.onboarding-item.is-done .onboarding-title,
.onboarding-item.is-done .onboarding-desc {
  color: var(--el-text-color-secondary);
}
@media (max-width: 1100px) {
  .onboarding-steps {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
