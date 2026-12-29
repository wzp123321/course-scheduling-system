<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { batchUpdateStudentGrade } from '@/api/student'
import { useDictsStore } from '@/stores/dicts'
import type { StudentListItemVO } from '@/types/student'

/**
 * 批量升年级：为所选在读/暂停学生统一选择目标年级。
 * 整批提交，任一学生失败则整批回滚。
 */
const visible = defineModel<boolean>({ default: false })
const props = withDefaults(defineProps<{ students?: StudentListItemVO[] }>(), { students: () => [] })
const emit = defineEmits<{ done: [count: number] }>()

const dicts = useDictsStore()
const targetGradeCode = ref('')
const submitting = ref(false)
const gradeOptions = computed(() => dicts.options('grade'))

watch(visible, (show) => {
  if (show) {
    targetGradeCode.value = ''
    void dicts.ensureLoaded()
  }
})

async function submit(): Promise<void> {
  if (submitting.value) return
  const ids = props.students.map((student) => student.id)
  if (ids.length === 0) return
  if (!targetGradeCode.value) {
    ElMessage.warning('请选择目标年级')
    return
  }
  submitting.value = true
  try {
    const result = await batchUpdateStudentGrade({ studentIds: ids, targetGradeCode: targetGradeCode.value })
    ElMessage.success(`已将 ${result.count} 名学生调整到${dicts.labelOf('grade', targetGradeCode.value)}`)
    visible.value = false
    emit('done', result.count)
  } catch {
    // 错误由请求层统一提示，弹窗保持打开
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="批量升年级" width="460px" :close-on-click-modal="!submitting">
    <div class="batch-tip">
      已选 {{ students.length }} 名学生；仅支持在读或暂停学生，未选择目标年级的将保持不变。
    </div>
    <el-form label-position="top" @submit.prevent="submit">
      <el-form-item label="目标年级" required>
        <el-select v-model="targetGradeCode" placeholder="请选择目标年级" style="width: 100%" :disabled="submitting">
          <el-option v-for="opt in gradeOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">确认调整</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.batch-tip {
  margin-bottom: 12px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
}
</style>
