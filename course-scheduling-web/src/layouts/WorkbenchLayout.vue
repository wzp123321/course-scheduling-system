<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AccountMenu from '@/components/AccountMenu.vue'
import AppSwitcher from '@/components/AppSwitcher.vue'
import { todayCnLabel } from '@/utils/date'

const route = useRoute()
const pageTitle = computed(() => route.meta.title ?? '今日工作台')
const todayLabel = todayCnLabel()
</script>

<template>
  <div class="wb-shell">
    <header class="wb-header">
      <div class="wb-brand">
        <div class="logo-sq">课</div>
        <div class="brand-name">课时管理</div>
        <span class="wb-title">{{ pageTitle }}</span>
      </div>
      <div class="hd-right">
        <AppSwitcher />
        <span class="hd-date">{{ todayLabel }}</span>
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
