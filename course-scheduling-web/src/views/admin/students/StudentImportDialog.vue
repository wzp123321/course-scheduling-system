<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Download, UploadFilled } from '@element-plus/icons-vue'
import { importStudentsUpsert } from '@/api/student'
import { useDictsStore } from '@/stores/dicts'
import { useEnumsStore } from '@/stores/enums'
import { useSubjectsStore } from '@/stores/subjects'
import type { StudentCreateReq, StudentImportUpsertResultVO } from '@/types/student'
import { downloadStudentTemplate, parseStudentImportFile } from './studentExcel'

const visible = defineModel<boolean>({ default: false })
const emit = defineEmits<{ done: [] }>()

const subjectsStore = useSubjectsStore()
const dictsStore = useDictsStore()
const enumsStore = useEnumsStore()

const fileName = ref('')
const parsedRows = ref<StudentCreateReq[]>([])
const parseErrors = ref<string[]>([])
const result = ref<StudentImportUpsertResultVO | null>(null)
const submitting = ref(false)
const parsing = ref(false)

watch(visible, (show) => {
  if (show) reset()
})

// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
function reset(): void {
  fileName.value = ''
  parsedRows.value = []
  parseErrors.value = []
  result.value = null
  submitting.value = false
  parsing.value = false
}

const onTemplate = async (): Promise<void> => {
  const [subjects] = await Promise.all([subjectsStore.loadEnabled(), dictsStore.ensureLoaded()])
  await downloadStudentTemplate(
    subjects ?? [],
    dictsStore.options('grade').map((item) => item.label),
  )
};

const onFileChange = async (file: { raw: File }): Promise<void> => {
  fileName.value = file.raw.name
  result.value = null
  parseErrors.value = []
  parsedRows.value = []
  parsing.value = true
  try {
    const subjects = (await subjectsStore.loadEnabled()) ?? []
    await dictsStore.ensureLoaded()
    const parsed = await parseStudentImportFile(
      file.raw,
      subjects,
      dictsStore.items('grade'),
      enumsStore.options('gender'),
    )
    parsedRows.value = parsed.rows
    parseErrors.value = parsed.errors
  } catch (err) {
    console.error('[StudentImport] 文件解析失败', err)
    parseErrors.value = ['文件解析失败，请检查文件格式后重试']
  } finally {
    parsing.value = false
  }
};

const submit = async (): Promise<void> => {
  if (submitting.value || parsedRows.value.length === 0) return
  submitting.value = true
  try {
    const res = await importStudentsUpsert(parsedRows.value)
    result.value = res
    if (res.created + res.updated > 0) {
      emit('done')
    }
    if (res.failed === 0) {
      ElMessage.success(`导入完成：新增 ${res.created} 名，更新 ${res.updated} 名`)
    }
  } finally {
    submitting.value = false
  }
};
</script>

<template>
  <el-dialog v-model="visible" title="导入学生" width="620px" :close-on-click-modal="false">
    <div class="import-head">
      <el-button :icon="Download" @click="onTemplate">下载导入模板</el-button>
      <span class="import-hint">
        支持 .xlsx / .csv，最多 200 行；住址须含省/市/区；按姓名 + 家长电话匹配更新或新增
      </span>
    </div>
    <el-upload
      class="import-upload"
      drag
      action="#"
      :auto-upload="false"
      :show-file-list="false"
      accept=".xlsx,.csv"
      :disabled="parsing || submitting"
      @change="onFileChange"
    >
      <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
      <div class="el-upload__text">将文件拖到此处，或<em>点击选择文件</em></div>
      <template #tip>
        <div class="import-file">{{ fileName || '尚未选择文件' }}</div>
      </template>
    </el-upload>

    <div v-if="parseErrors.length" class="import-errors">
      <div class="import-errors-title">解析错误（{{ parseErrors.length }}）</div>
      <div v-for="(msg, i) in parseErrors" :key="i" class="import-error-line">{{ msg }}</div>
    </div>

    <div v-if="parsedRows.length" class="import-summary">
      已解析 {{ parsedRows.length }} 行待导入，确认后逐行校验并查重：文件内姓名与家长电话重复的行会被拒绝，失败行不影响其他行。
    </div>

    <div v-if="result" class="import-result">
      <el-alert
        :type="result.failed === 0 ? 'success' : 'warning'"
        :closable="false"
        show-icon
        :title="`导入完成：新增 ${result.created} 条，更新 ${result.updated} 条，失败 ${result.failed} 条`"
      />
      <el-table v-if="result.errors.length" :data="result.errors" max-height="200" class="import-result-table">
        <el-table-column prop="row" label="行号" width="70" />
        <el-table-column prop="name" label="姓名" width="110" />
        <el-table-column prop="message" label="失败原因" />
      </el-table>
    </div>

    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">{{ result ? '关闭' : '取消' }}</el-button>
      <el-button
        v-if="!result"
        type="primary"
        :loading="submitting"
        :disabled="parsedRows.length === 0"
        @click="submit"
      >
        确认导入（{{ parsedRows.length }}）
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.import-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.import-hint,
.import-file {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.import-upload {
  width: 100%;
}
.import-summary {
  margin-top: 12px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.import-errors {
  margin-top: 12px;
  padding: 10px 12px;
  border: 1px solid var(--el-color-danger-light-7);
  border-radius: 4px;
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
  font-size: 12px;
  max-height: 140px;
  overflow: auto;
}
.import-errors-title {
  font-weight: 600;
  margin-bottom: 4px;
}
.import-error-line {
  line-height: 1.8;
}
.import-result {
  margin-top: 12px;
}
.import-result-table {
  margin-top: 8px;
}
</style>
