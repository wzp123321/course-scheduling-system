<script setup lang="ts">
import { computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

/** 全局工作区切换（工作台 / 管理后台）：记住最近访问的管理页，切回时原位恢复。 */
const ADMIN_LAST_KEY = 'css:lastAdminPath'

const route = useRoute()
const router = useRouter()
const active = computed(() => (route.meta.area === 'workbench' ? 'workbench' : 'admin'))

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

function go(target: 'workbench' | 'admin'): void {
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
}
</script>

<template>
  <div class="app-switcher" role="tablist" aria-label="工作区切换">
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
.app-switcher {
  display: inline-flex;
  align-items: center;
  padding: 3px;
  gap: 2px;
  background: #f2f3f5;
  border-radius: 6px;
}
.app-switcher button {
  border: none;
  background: transparent;
  color: #4e5969;
  font-size: 13px;
  font-weight: 500;
  line-height: 24px;
  padding: 0 14px;
  border-radius: 4px;
  cursor: pointer;
  transition: background 0.15s, color 0.15s, box-shadow 0.15s;
}
.app-switcher button:hover:not(.active) {
  color: #1d2129;
}
.app-switcher button.active {
  background: #fff;
  color: #2b62e6;
  box-shadow: 0 1px 2px rgba(29, 33, 41, 0.08);
}
</style>
