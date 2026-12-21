<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AccountMenu from '@/components/AccountMenu.vue'

const route = useRoute()
const router = useRouter()

const pageTitle = computed(() => route.meta.title ?? '今日工作台')

function goAdmin(): void {
  void router.push('/admin/analytics')
}
</script>

<template>
  <div class="wb-shell">
    <header class="wb-header">
      <div class="wb-brand">
        <div class="logo-sq">课</div>
        <div class="brand-name">课时管理 · 工作台</div>
        <span class="wb-title">{{ pageTitle }}</span>
      </div>
      <div class="hd-right">
        <el-button link type="primary" @click="goAdmin">进入管理后台</el-button>
        <AccountMenu />
      </div>
    </header>

    <main class="main wb-main">
      <div class="page">
        <router-view />
      </div>
    </main>
  </div>
</template>
