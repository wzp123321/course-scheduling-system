<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ChatDotRound } from '@element-plus/icons-vue'
import { useAgentStore } from '@/stores/agent'

/**
 * 右下角悬浮入口：可拖拽调整位置并记忆；单击打开抽屉，拖动不触发点击。
 * 抽屉打开期间隐藏（由抽屉头部按钮 / ESC 关闭），可用性由抽屉内的状态区呈现。
 */
const STORAGE_KEY = 'css-agent-launcher-pos'
const LAUNCHER_SIZE = 54
const EDGE_GAP = 28
const MIN_GAP = 8
const DRAG_THRESHOLD = 5

const agent = useAgentStore()
const running = computed(() => agent.activeRun?.status === 'RUNNING')

const pos = ref<{ x: number; y: number } | null>(null)
const dragging = ref(false)
let startPointer = { x: 0, y: 0 }
let startPos = { x: 0, y: 0 }
let moved = false

const clamp = (x: number, y: number): { x: number; y: number } => {
  const size = window.innerWidth < 640 ? 48 : LAUNCHER_SIZE
  return {
    x: Math.min(Math.max(MIN_GAP, x), Math.max(MIN_GAP, window.innerWidth - size - MIN_GAP)),
    y: Math.min(Math.max(MIN_GAP, y), Math.max(MIN_GAP, window.innerHeight - size - MIN_GAP)),
  }
};

const defaultPos = (): { x: number; y: number } => {
  const size = window.innerWidth < 640 ? 48 : LAUNCHER_SIZE
  return clamp(window.innerWidth - EDGE_GAP - size, window.innerHeight - EDGE_GAP - size)
};

const loadPos = (): void => {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw) as { x?: unknown; y?: unknown }
      if (
        typeof parsed.x === 'number' && Number.isFinite(parsed.x) &&
        typeof parsed.y === 'number' && Number.isFinite(parsed.y)
      ) {
        pos.value = clamp(parsed.x, parsed.y)
        return
      }
    }
  } catch {
    // 本地存储不可用时退回默认位置
  }
  pos.value = defaultPos()
};

const persistPos = (): void => {
  if (!pos.value) return
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(pos.value))
  } catch {
    // 本地存储不可用时仅本次会话生效
  }
};

const onPointerDown = (event: PointerEvent): void => {
  if (event.pointerType === 'mouse' && event.button !== 0) return
  const target = event.currentTarget as HTMLElement
  target.setPointerCapture(event.pointerId)
  startPointer = { x: event.clientX, y: event.clientY }
  startPos = pos.value ?? defaultPos()
  moved = false
  dragging.value = true
};

const onPointerMove = (event: PointerEvent): void => {
  if (!dragging.value) return
  const dx = event.clientX - startPointer.x
  const dy = event.clientY - startPointer.y
  if (!moved && Math.hypot(dx, dy) > DRAG_THRESHOLD) moved = true
  if (moved) pos.value = clamp(startPos.x + dx, startPos.y + dy)
};

const onPointerUp = (event: PointerEvent): void => {
  if (!dragging.value) return
  dragging.value = false
  const target = event.currentTarget as HTMLElement
  if (target.hasPointerCapture?.(event.pointerId)) target.releasePointerCapture(event.pointerId)
  if (moved) persistPos()
  else agent.openDrawer()
};

const onPointerCancel = (): void => {
  dragging.value = false
  moved = false
  pos.value = startPos
};

const onResize = (): void => {
  if (pos.value) pos.value = clamp(pos.value.x, pos.value.y)
};

onMounted(() => {
  loadPos()
  window.addEventListener('resize', onResize)
})
onBeforeUnmount(() => window.removeEventListener('resize', onResize))
</script>

<template>
  <div
    v-if="!agent.opened"
    class="agent-launcher-wrap"
    :class="{ 'is-dragging': dragging }"
    :style="pos ? { left: `${pos.x}px`, top: `${pos.y}px`, right: 'auto', bottom: 'auto' } : undefined"
  >
    <span v-if="!dragging" class="agent-launcher-tip">教师助手</span>
    <el-badge :is-dot="running" class="agent-launcher-badge">
      <button
        type="button"
        class="agent-launcher"
        aria-label="点击打开教师助手，拖拽可移动位置"
        @pointerdown="onPointerDown"
        @pointermove="onPointerMove"
        @pointerup="onPointerUp"
        @pointercancel="onPointerCancel"
      >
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
  width: 54px;
  height: 54px;
  z-index: 2100;
  /* 悬停提示展开时也不能让整块透明区域挡住页面右下角的分页/行操作。 */
  pointer-events: none;
}
.agent-launcher-tip {
  position: absolute;
  right: calc(100% + 10px);
  top: 50%;
  padding: 6px 12px;
  border-radius: var(--el-border-radius-base);
  background: var(--el-text-color-primary);
  color: var(--el-color-white);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.02em;
  white-space: nowrap;
  opacity: 0;
  transform: translateY(-50%) translateX(6px);
  transition: opacity 0.22s ease, transform 0.22s ease;
  pointer-events: none;
}
.agent-launcher-wrap:hover .agent-launcher-tip {
  opacity: 1;
  transform: translateY(-50%) translateX(0);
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
  cursor: grab;
  pointer-events: auto;
  touch-action: none;
  user-select: none;
  box-shadow: var(--el-box-shadow-light);
  transition: background-color 0.2s ease, box-shadow 0.2s ease;
}
.agent-launcher-wrap.is-dragging .agent-launcher {
  cursor: grabbing;
  background: var(--el-color-primary-light-3);
}
.agent-launcher:hover {
  background: var(--el-color-primary-light-3);
}
.agent-launcher-icon {
  font-size: 26px;
}
@media (max-width: 640px) {
  .agent-launcher-wrap {
    right: 16px;
    bottom: 16px;
    width: 48px;
    height: 48px;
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
