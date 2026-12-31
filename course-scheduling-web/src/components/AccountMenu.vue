<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown } from '@element-plus/icons-vue'
import ChangePasswordDialog from './ChangePasswordDialog.vue'
import DeleteAccountDialog from './DeleteAccountDialog.vue'
import FeedbackDialog from './feedback/FeedbackDialog.vue'
import RoleAvatar from './RoleAvatar.vue'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'

const auth = useAuthStore()
const themeStore = useThemeStore()
const router = useRouter()
const pwdVisible = ref(false)
const deleteVisible = ref(false)
const feedbackVisible = ref(false)
const themeActionText = computed(() => (themeStore.theme === 'dark' ? '切换到浅色' : '切换到深色'))

function onCommand(command: string | number | object): void {
  if (command === 'theme') {
    themeStore.toggle()
  } else if (command === 'pwd') {
    pwdVisible.value = true
  } else if (command === 'feedback') {
    feedbackVisible.value = true
  } else if (command === 'delete') {
    deleteVisible.value = true
  } else if (command === 'logout') {
    void handleLogout()
  }
}

async function handleLogout(): Promise<void> {
  try {
    await ElMessageBox.confirm('确定退出登录吗？', '退出登录', {
      type: 'warning',
      confirmButtonText: '退出',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  auth.logout()
  await router.replace({ name: 'login' })
  ElMessage.info('已退出登录')
}
</script>

<template>
  <el-dropdown trigger="click" @command="onCommand">
    <div class="hd-user">
      <RoleAvatar class="u-avatar" role="TEACHER" :size="24" :name="auth.displayName" />
      <span class="u-name">{{ auth.displayName }}</span>
      <el-icon><ArrowDown /></el-icon>
    </div>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item command="feedback">使用反馈</el-dropdown-item>
        <el-dropdown-item command="pwd">修改密码</el-dropdown-item>
        <el-dropdown-item command="theme">{{ themeActionText }}</el-dropdown-item>
        <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
        <el-dropdown-item command="delete">注销账号</el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
  <ChangePasswordDialog v-model="pwdVisible" />
  <DeleteAccountDialog v-model="deleteVisible" />
  <FeedbackDialog v-model="feedbackVisible" />
</template>
