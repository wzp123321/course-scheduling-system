<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import OnboardingSteps from './OnboardingSteps.vue'
import { useAuthStore } from '@/stores/auth'
import type { OnboardingStatusVO } from '@/types/teacher'
import { isOnboardingAllDone } from '@/utils/onboarding'

/**
 * 管理端首页顶部平铺的「新手指引」卡片：4 项上手清单 + 工作台三条说明，不使用弹窗。
 * 展示条件：画像已完善且未手动关闭；不因四项已全部完成或完成态接口失败而隐藏（状态未知时按未完成渲染）。
 * 「不再显示」调 guide-ack(ADMIN_CHECKLIST)，成功后写回 teacher 并隐藏；失败保留卡片可重试。
 */
const props = defineProps<{ status: OnboardingStatusVO | null }>()
const auth = useAuthStore()
const dismissing = ref(false)

const visible = computed(() => {
  if (!auth.profileCompleted) return false
  return !auth.teacher?.adminChecklistDismissedAt
})

const allDone = computed(() => (props.status ? isOnboardingAllDone(props.status) : false))

const dismiss = async (): Promise<void> => {
  if (dismissing.value) return
  dismissing.value = true
  try {
    await auth.ackGuide('ADMIN_CHECKLIST')
    ElMessage.success('已关闭新手指引，不再展示')
  } catch {
    // 请求失败清单保留可再次点击，错误提示由请求层统一处理
  } finally {
    dismissing.value = false
  }
};
</script>

<template>
  <section v-if="visible" class="panel onboarding-checklist" aria-label="新手指引">
    <header class="onboarding-head">
      <div class="onboarding-head-text">
        <span class="panel-title">新手指引</span>
        <span class="panel-sub">{{ allDone ? '4 步都已完成，可随时回看' : '完成下面 4 步，就能跑通排课与收款' }}</span>
      </div>
      <el-button link class="onboarding-dismiss" :loading="dismissing" @click="dismiss">
        不再显示
      </el-button>
    </header>
    <OnboardingSteps :status="status" />
    <div class="onboarding-notes">
      <div class="onboarding-notes-title">工作台怎么用</div>
      <ul class="guide-notes">
        <li>左侧视图：驾驶舱看整体，今日课程点课，月度概况与明细看统计。</li>
        <li>左下角「切换到管理后台」：学生、排课与收费单都在管理后台处理。</li>
        <li>右下角 AI 按钮是教师助手：不知道点哪里可以直接问它。</li>
      </ul>
    </div>
  </section>
</template>

<style scoped>
.onboarding-checklist {
  margin-bottom: 12px;
}
.onboarding-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 16px;
}
.onboarding-head-text {
  display: flex;
  flex-direction: column;
}
.onboarding-dismiss {
  flex: 0 0 auto;
  padding: 0;
  color: var(--el-text-color-secondary);
  font-size: var(--css-font-sm);
}
.onboarding-notes {
  margin: 0 16px;
  padding: 10px 0 14px;
  border-top: 1px solid var(--el-border-color-lighter);
}
.onboarding-notes-title {
  margin-bottom: 4px;
  color: var(--el-text-color-regular);
  font-size: var(--css-font-sm);
  font-weight: 600;
}
.guide-notes {
  margin: 0;
  padding-left: 18px;
  color: var(--el-text-color-secondary);
  font-size: var(--css-font-xs);
  line-height: 1.8;
}
</style>
