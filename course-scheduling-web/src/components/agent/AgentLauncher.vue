<script setup lang="ts">
import { computed } from 'vue'
import { useAgentStore } from '@/stores/agent'

/**
 * 右下角悬浮入口：自绘对话星光图标，打开时切换为关闭态。
 * 只负责开合抽屉，可用性由抽屉内的状态区呈现。
 */
const agent = useAgentStore()
const running = computed(() => agent.activeRun?.status === 'RUNNING')
</script>

<template>
  <div class="agent-launcher-wrap">
    <transition name="agent-tip">
      <span v-if="!agent.opened" class="agent-launcher-tip">教师助手</span>
    </transition>
    <button
      type="button"
      class="agent-launcher"
      :class="{ 'is-open': agent.opened, 'is-running': running }"
      :aria-label="agent.opened ? '关闭教师助手' : '打开教师助手'"
      :aria-expanded="agent.opened"
      @click="agent.opened ? agent.closeDrawer() : agent.openDrawer()"
    >
      <span v-if="running" class="agent-launcher-pulse" aria-hidden="true"></span>
      <svg v-if="!agent.opened" class="agent-launcher-icon" viewBox="0 0 32 32" fill="none" aria-hidden="true">
        <path
          d="M8.5 7.5h15a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3h-7.2l-4.6 3.4a.8.8 0 0 1-1.27-.64V22.5H8.5a3 3 0 0 1-3-3v-9a3 3 0 0 1 3-3Z"
          stroke="currentColor"
          stroke-width="2"
          stroke-linejoin="round"
        />
        <path
          d="m19.8 11.3.72 1.98 1.98.72-1.98.72-.72 1.98-.72-1.98-1.98-.72 1.98-.72.72-1.98Z"
          fill="currentColor"
        />
        <circle cx="11.6" cy="15.5" r="1.2" fill="currentColor" />
      </svg>
      <svg v-else class="agent-launcher-icon" viewBox="0 0 32 32" fill="none" aria-hidden="true">
        <path d="M11 11l10 10M21 11L11 21" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" />
      </svg>
    </button>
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
}
.agent-launcher-tip {
  padding: 6px 12px;
  border-radius: 10px;
  background: rgba(24, 39, 75, 0.86);
  color: #fff;
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.02em;
  white-space: nowrap;
  box-shadow: 0 6px 18px rgba(24, 39, 75, 0.16);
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
  border: 1px solid rgba(255, 255, 255, 0.28);
  border-radius: 18px;
  background: linear-gradient(140deg, #3b7bff 0%, #2b62e6 48%, #6b56e8 100%);
  color: #fff;
  cursor: pointer;
  box-shadow: 0 12px 28px rgba(43, 98, 230, 0.34), 0 2px 6px rgba(24, 39, 75, 0.12);
  transition: transform 0.22s cubic-bezier(0.22, 1, 0.36, 1), box-shadow 0.22s ease;
}
.agent-launcher:hover {
  transform: translateY(-3px);
  box-shadow: 0 16px 34px rgba(43, 98, 230, 0.42), 0 4px 10px rgba(24, 39, 75, 0.14);
}
.agent-launcher:active {
  transform: translateY(-1px) scale(0.97);
}
.agent-launcher.is-open {
  background: linear-gradient(140deg, #273b66 0%, #1c2b4d 100%);
  box-shadow: 0 10px 24px rgba(24, 39, 75, 0.28);
}
.agent-launcher-icon {
  width: 28px;
  height: 28px;
}
.agent-launcher-pulse {
  position: absolute;
  inset: -5px;
  border-radius: 22px;
  border: 2px solid rgba(90, 150, 255, 0.55);
  animation: agent-launcher-breathe 1.8s ease-in-out infinite;
}
@keyframes agent-launcher-breathe {
  0%, 100% { transform: scale(0.96); opacity: 0.35; }
  50% { transform: scale(1.06); opacity: 0.9; }
}
@media (max-width: 640px) {
  .agent-launcher-wrap {
    right: 16px;
    bottom: 16px;
  }
  .agent-launcher {
    width: 48px;
    height: 48px;
    border-radius: 16px;
  }
}
</style>
