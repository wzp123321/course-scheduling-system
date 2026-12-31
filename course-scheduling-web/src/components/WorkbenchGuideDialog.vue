<script setup lang="ts">
import { ref, watch } from 'vue'
import { useAuthStore } from '@/stores/auth'

/**
 * 工作台首次指引：三条说明，一次性展示。
 * 「知道了」与关闭（右上角 / 方式等效）都调 guide-ack(WORKBENCH) 写回 teacher；
 * 请求失败静默吞掉，本次会话不再弹（由 WorkbenchLayout 的会话标记保证）。
 */
const visible = defineModel<boolean>({ default: false })
const auth = useAuthStore()
let shownOnce = visible.value
const acked = ref(false)

watch(visible, (show) => {
  if (show) {
    shownOnce = true
    return
  }
  if (!shownOnce || acked.value) return
  acked.value = true
  void auth.ackGuide('WORKBENCH').catch(() => {
    // 静默：失败不阻塞关闭，本次会话也不再重复弹出
  })
})
</script>

<template>
  <el-dialog v-model="visible" title="工作台使用指引" width="520px" append-to-body>
    <ul class="workbench-guide-notes">
      <li>
        <span class="note-key">左侧视图</span>
        驾驶舱看整体，今日课程点课，月度概况与明细看统计。
      </li>
      <li>
        <span class="note-key">左下角切换</span>
        点「切换到管理后台」去排课、管学生与处理收费单。
      </li>
      <li>
        <span class="note-key">右下角 AI 按钮</span>
        教师助手，不知道点哪里可以直接问它。
      </li>
    </ul>
    <template #footer>
      <el-button type="primary" @click="visible = false">知道了</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.workbench-guide-notes {
  margin: 0;
  padding-left: 18px;
  color: var(--el-text-color-regular);
  font-size: var(--css-font-base);
  line-height: 1.9;
}
.note-key {
  margin-right: 6px;
  color: var(--el-text-color-primary);
  font-weight: 600;
}
</style>
