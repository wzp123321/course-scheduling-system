<script setup lang="ts">
import { ref } from 'vue'
import { ChatDotRound, Moon, Sunny } from '@element-plus/icons-vue'
import FeedbackDialog from '@/components/feedback/FeedbackDialog.vue'
import { useThemeStore } from '@/stores/theme'

const themeStore = useThemeStore()
const feedbackVisible = ref(false)
</script>

<template>
  <button
    type="button"
    class="topbar-icon-btn topbar-theme-btn"
    :aria-label="themeStore.theme === 'dark' ? '切换到浅色主题' : '切换到深色主题'"
    :title="themeStore.theme === 'dark' ? '切换到浅色主题' : '切换到深色主题'"
    @click="themeStore.toggle()"
  >
    <el-icon :size="15"><Sunny v-if="themeStore.theme === 'dark'" /><Moon v-else /></el-icon>
  </button>
  <button
    type="button"
    class="topbar-icon-btn topbar-feedback-btn"
    aria-label="问题反馈"
    title="问题反馈"
    @click="feedbackVisible = true"
  >
    <el-icon :size="15"><ChatDotRound /></el-icon>
  </button>
  <FeedbackDialog v-model="feedbackVisible" />
</template>
