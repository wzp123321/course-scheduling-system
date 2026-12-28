<script setup lang="ts">
import { computed } from 'vue'
import { ChatDotRound } from '@element-plus/icons-vue'
import { useAgentStore } from '@/stores/agent'

/**
 * 右下角悬浮入口：抽屉打开期间隐藏（由抽屉头部按钮 / ESC 关闭），只负责打开抽屉。
 * 可用性由抽屉内的状态区呈现。
 */
const agent = useAgentStore()
const running = computed(() => agent.activeRun?.status === 'RUNNING')
</script>

<template>
  <div v-if="!agent.opened" class="agent-launcher-wrap">
    <span class="agent-launcher-tip">教师助手</span>
    <el-badge :is-dot="running" class="agent-launcher-badge">
      <button type="button" class="agent-launcher" aria-label="打开教师助手" @click="agent.openDrawer()">
        <el-icon class="agent-launcher-icon"><ChatDotRound /></el-icon>
      </button>
    </el-badge>
  </div>
</template>

<style scoped>
.agent-launcher-wrap {
  position: fixed;
  right: 28px;
  bottom: 28px;
  z-index: 2100;
  display: flex;
  align-items: center;
  gap: 10px;
  /* 悬停提示展开时也不能让整块透明区域挡住页面右下角的分页/行操作。 */
  pointer-events: none;
}
.agent-launcher-tip {
  padding: 6px 12px;
  border-radius: var(--el-border-radius-base);
  background: var(--el-text-color-primary);
  color: var(--el-color-white);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.02em;
  white-space: nowrap;
  opacity: 0;
  transform: translateX(6px);
  transition: opacity 0.22s ease, transform 0.22s ease;
  pointer-events: none;
}
.agent-launcher-wrap:hover .agent-launcher-tip {
  opacity: 1;
  transform: translateX(0);
}
.agent-launcher {
  position: relative;
  width: 54px;
  height: 54px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: 0;
  border-radius: var(--el-border-radius-round);
  background: var(--el-color-primary);
  color: var(--el-color-white);
  cursor: pointer;
  pointer-events: auto;
  box-shadow: var(--el-box-shadow-light);
  transition: background-color 0.2s ease, box-shadow 0.2s ease, transform 0.2s ease;
}
.agent-launcher:hover {
  background: var(--el-color-primary-light-3);
  box-shadow: var(--el-box-shadow-light);
}
.agent-launcher:active {
  transform: scale(0.97);
}
.agent-launcher-icon {
  font-size: 26px;
}
@media (max-width: 640px) {
  .agent-launcher-wrap {
    right: 16px;
    bottom: 16px;
  }
  .agent-launcher {
    width: 48px;
    height: 48px;
  }
  .agent-launcher-icon {
    font-size: 22px;
  }
}
</style>
