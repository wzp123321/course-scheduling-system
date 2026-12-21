<script setup lang="ts">
import { onMounted } from 'vue'
import ProfileGuideDialog from '@/components/ProfileGuideDialog.vue'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()

// 刷新后校准本地会话：已登录则非阻塞拉取当前教师（401 由请求层统一处理）
onMounted(() => {
  if (auth.isLoggedIn) {
    void auth.fetchMe().catch(() => {
      // 请求层已统一提示并处理登录失效
    })
  }
})
</script>

<template>
  <router-view />
  <ProfileGuideDialog />
</template>
