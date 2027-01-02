<script setup lang="ts">
import { computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Switch } from '@element-plus/icons-vue'

/** 全局工作区切换（工作台 / 管理后台）：记住最近访问的管理页，切回时原位恢复。 */
withDefaults(
  defineProps<{
    /** 仅显示图标按钮：用于工作台左侧栏底部，与老师信息并排 */
    iconOnly?: boolean
  }>(),
  { iconOnly: false },
)
const ADMIN_LAST_KEY = 'css:lastAdminPath'

const route = useRoute()
const router = useRouter()
const active = computed(() => (route.meta.area === 'workbench' ? 'workbench' : 'admin'))
const iconTarget = computed<'workbench' | 'admin'>(() => (active.value === 'workbench' ? 'admin' : 'workbench'))
const iconLabel = computed(() => (iconTarget.value === 'admin' ? '切换到管理后台' : '切换到工作台'))

watch(
  () => route.path,
  (path) => {
    if (!path.startsWith('/admin/')) return
    try {
      sessionStorage.setItem(ADMIN_LAST_KEY, path)
    } catch {
      // 忽略存储不可用
    }
  },
  { immediate: true },
)

const go = (target: 'workbench' | 'admin'): void => {
  if (target === active.value) return
  if (target === 'workbench') {
    void router.push('/workbench')
    return
  }
  let last = ''
  try {
    last = sessionStorage.getItem(ADMIN_LAST_KEY) ?? ''
  } catch {
    // 无痕 / storage 不可用时回退默认页
  }
  void router.push(last.startsWith('/admin/') ? last : '/admin/analytics')
};
</script>

<template>
  <button
    v-if="iconOnly"
    type="button"
    class="app-switcher-icon"
    :title="iconLabel"
    :aria-label="iconLabel"
    @click="go(iconTarget)"
  >
    <el-icon><Switch /></el-icon>
  </button>
  <div v-else class="app-switcher" role="tablist" aria-label="工作区切换">
    <button
      type="button"
      role="tab"
      :aria-selected="active === 'workbench'"
      :class="{ active: active === 'workbench' }"
      @click="go('workbench')"
    >
      工作台
    </button>
    <button
      type="button"
      role="tab"
      :aria-selected="active === 'admin'"
      :class="{ active: active === 'admin' }"
      @click="go('admin')"
    >
      管理后台
    </button>
  </div>
</template>

<style scoped>
.app-switcher-icon {
  display: inline-grid;
  width: 28px;
  height: 28px;
  padding: 0;
  flex: 0 0 auto;
  place-items: center;
  border: 1px solid var(--el-border-color);
  border-radius: 5px;
  color: var(--el-text-color-regular);
  background: var(--el-bg-color);
  font-size: 15px;
  cursor: pointer;
  transition: border-color 0.15s, color 0.15s, background 0.15s;
}
.app-switcher-icon:hover {
  border-color: var(--el-color-primary-light-5);
  color: var(--el-color-primary-dark-2);
  background: var(--el-color-primary-light-9);
}
.app-switcher-icon:focus-visible {
  outline: 2px solid var(--el-color-primary-light-5);
  outline-offset: 1px;
}
.app-switcher {
  display: inline-flex;
  align-items: center;
  padding: 3px;
  gap: 2px;
  background: var(--el-fill-color);
  border-radius: 6px;
}
.app-switcher button {
  border: none;
  background: transparent;
  color: var(--el-text-color-regular);
  font-size: 13px;
  font-weight: 500;
  line-height: 24px;
  padding: 0 14px;
  border-radius: 4px;
  cursor: pointer;
  transition: background 0.15s, color 0.15s, box-shadow 0.15s;
}
.app-switcher button:hover:not(.active) {
  color: var(--el-text-color-primary);
}
.app-switcher button.active {
  background: var(--el-bg-color);
  color: var(--el-color-primary);
  box-shadow: var(--el-box-shadow-light);
}
</style>
