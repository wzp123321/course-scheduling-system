<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, Plus, Search } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { cleanParams } from '@/api/request'
import { getStudent, listStudents } from '@/api/student'
import { usePagination } from '@/composables/usePagination'
import { useEnumsStore } from '@/stores/enums'
import { useDictsStore } from '@/stores/dicts'
import { useAgentContextStore } from '@/stores/agentContext'
import type {
  StudentAction,
  StudentDetailVO,
  StudentListItemVO,
  StudentStateResultVO,
} from '@/types/student'
import { debounce } from '@/utils/debounce'
import { formatYuan } from '@/utils/money'
import { positiveIdQuery, singleQueryValue, stripGuideQuery } from '@/utils/agent'
import StatusTag from '@/components/StatusTag.vue'
import StudentFormDialog from './students/StudentFormDialog.vue'
import StudentPriceDialog from './students/StudentPriceDialog.vue'
import StudentActionDialog from './students/StudentActionDialog.vue'
import StudentDetailDrawer from './students/StudentDetailDrawer.vue'
import WithdrawResultDialog from './students/WithdrawResultDialog.vue'
import { isStudentAction, statusActions, studentMenuItems } from './students/studentActions'

/**
 * 学生管理（frontend-design §4.3.1 / 契约 §5）：
 * 筛选（姓名防抖 / 年级精确 / 状态）+ 列表 + 新增 / 编辑 / 改单价 / 状态操作（备注 + 图片）/ 详情抽屉 / 退课结算结果。
 * 单价按「学生 + 学科」记录；暂停 / 结课 / 退课在档案上操作，每次状态变更留痕。
 */
const enums = useEnumsStore()
const dicts = useDictsStore()
const route = useRoute()
const router = useRouter()
const agentContext = useAgentContextStore()
const CONTEXT_OWNER = 'admin-students'

const query = reactive({ keyword: '', gradeCode: '', status: '' })
const statusOptions = computed(() => enums.options('studentStatus'))
const gradeOptions = computed(() => dicts.options('grade'))

const { page, size, total, list, loading, search, reload, onSizeChange, onPageChange } =
  usePagination<StudentListItemVO>((p) =>
    listStudents({
      ...cleanParams({
        keyword: query.keyword.trim() || undefined,
        gradeCode: query.gradeCode || undefined,
        status: query.status || undefined,
      }),
      page: p.page,
      size: p.size,
    }),
  )

const debouncedSearch = debounce(() => {
  void search()
}, 300)

function onFilterInput(): void {
  debouncedSearch()
}

/** 清空输入框：取消防抖并立即查询 */
function onFilterClear(): void {
  debouncedSearch.cancel()
  void search()
}

function onStatusChange(): void {
  debouncedSearch.cancel()
  void search()
}

function resetFilters(): void {
  debouncedSearch.cancel()
  query.keyword = ''
  query.gradeCode = ''
  query.status = ''
  void search()
}

onMounted(() => {
  void enums.ensureLoaded()
  void dicts.ensureLoaded()
  void search()
})

onBeforeUnmount(() => {
  debouncedSearch.cancel()
})

/* ------------------------------ 弹窗 / 抽屉状态 ------------------------------ */

const formState = reactive<{ visible: boolean; studentId: number | null }>({
  visible: false,
  studentId: null,
})
const priceState = reactive<{ visible: boolean; student: StudentListItemVO | null }>({
  visible: false,
  student: null,
})
const actionState = reactive<{
  visible: boolean
  student: StudentListItemVO | null
  action: StudentAction | null
}>({
  visible: false,
  student: null,
  action: null,
})
const drawerState = reactive<{ visible: boolean; studentId: number | null }>({
  visible: false,
  studentId: null,
})
const withdrawResult = reactive<{
  visible: boolean
  studentName: string
  result: StudentStateResultVO | null
}>({
  visible: false,
  studentName: '',
  result: null,
})

const drawerRef = ref<InstanceType<typeof StudentDetailDrawer> | null>(null)

/* ------------------------------ 列表展示与操作 ------------------------------ */

/** 收费标准文案：语文 ¥200/节，数学 ¥180/节 */
function priceText(row: StudentListItemVO): string {
  const parts = (row.prices ?? []).map((price) => `${price.subjectName} ${formatYuan(price.unitPrice)}/节`)
  return parts.join('，') || '—'
}

function openAdd(): void {
  formState.studentId = null
  formState.visible = true
}

function openEdit(row: StudentListItemVO): void {
  formState.studentId = row.id
  formState.visible = true
}

function openDetail(row: StudentListItemVO): void {
  drawerState.studentId = row.id
  drawerState.visible = true
}

/** 「更多」下拉：修改单价 / 状态操作（按当前状态合法流转） */
function onRowCommand(row: StudentListItemVO, command: unknown): void {
  if (command === 'price') {
    priceState.student = row
    priceState.visible = true
    return
  }
  if (isStudentAction(command)) {
    actionState.student = row
    actionState.action = command
    actionState.visible = true
  }
}

/** 抽屉打开且为该生时刷新（详情 + 已激活 tab） */
function syncDrawer(studentId: number): void {
  if (drawerState.visible && drawerState.studentId === studentId) {
    void drawerRef.value?.reload()
  }
}

function onFormSaved(detail: StudentDetailVO): void {
  if (formState.studentId !== null) {
    void reload()
  } else {
    // 新增：列表按 id DESC 排序，回到第 1 页查看新生
    void search()
  }
  syncDrawer(detail.id)
}

function onPriceSaved(): void {
  const studentId = priceState.student?.id
  void reload()
  if (studentId !== undefined) syncDrawer(studentId)
}

function onActionSuccess(result: StudentStateResultVO): void {
  const action = actionState.action
  const student = actionState.student
  actionState.visible = false
  void reload()
  if (student) syncDrawer(student.id)
  if (action === 'withdraw' && result.settlement) {
    withdrawResult.studentName = student?.name ?? ''
    withdrawResult.result = result
    withdrawResult.visible = true
  }
}

function onDrawerEdit(detail: StudentDetailVO): void {
  drawerState.visible = false
  formState.studentId = detail.id
  formState.visible = true
}

function onDrawerEditPrice(detail: StudentDetailVO): void {
  priceState.student = detail
  priceState.visible = true
}

// ------------------------------ 助手：页面上下文登记（§10.6.1） ------------------------------
const contextStudentId = computed<number | null>(() => {
  if (drawerState.visible && drawerState.studentId !== null) return drawerState.studentId
  if (formState.visible) return formState.studentId
  if (priceState.visible && priceState.student) return priceState.student.id
  if (actionState.visible && actionState.student) return actionState.student.id
  return null
})
watch(
  contextStudentId,
  (id) => {
    agentContext.setPageContext(CONTEXT_OWNER, {
      routeName: 'admin-students',
      studentId: id ?? undefined,
    })
  },
  { immediate: true },
)
onBeforeUnmount(() => agentContext.clearPageContext(CONTEXT_OWNER))

// ------------------------------ 助手：引导 intent（§10.6.2） ------------------------------
const STUDENT_INTENT_ACTION: Record<string, 'pause' | 'resume' | 'close' | 'withdraw' | 'reopen'> = {
  pause: 'pause',
  resume: 'resume',
  close: 'close',
  withdraw: 'withdraw',
  reopen: 'reopen',
}
const GUIDE_INVALID = '引导已失效，请在原页面重新办理'
let guideFullPath = ''
let guideRunning = false

async function clearGuideQuery(): Promise<void> {
  if (route.query.intent === undefined) return
  const rest = stripGuideQuery(route.query as Record<string, unknown>, ['intent', 'studentId'])
  await router.replace({ path: route.path, query: rest })
}

async function handleGuideIntent(): Promise<void> {
  const intent = singleQueryValue(route.query.intent)
  if (!intent) {
    guideFullPath = ''
    return
  }
  const key = route.fullPath
  if (guideRunning || key === guideFullPath) return
  guideFullPath = key
  guideRunning = true
  try {
    if (intent === 'create') {
      openAdd()
      return
    }
    const isEdit = intent === 'edit'
    const isPrice = intent === 'price'
    const action = STUDENT_INTENT_ACTION[intent]
    if (!isEdit && !isPrice && !action) {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    const studentId = positiveIdQuery(singleQueryValue(route.query.studentId))
    if (studentId === null) {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    let detail: StudentDetailVO
    try {
      detail = await getStudent(studentId)
    } catch {
      // 不存在/跨教师：请求层已提示；不打开弹窗、不改用列表行
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    if (isEdit) {
      openEdit(detail)
      return
    }
    if (isPrice) {
      if (!studentMenuItems(detail).some((item) => item.key === 'price')) {
        ElMessage.warning(GUIDE_INVALID)
        return
      }
      onRowCommand(detail, 'price')
      return
    }
    if (action && statusActions(detail.status).includes(action)) {
      onRowCommand(detail, action)
      return
    }
    ElMessage.warning(GUIDE_INVALID)
  } finally {
    guideRunning = false
    await clearGuideQuery()
  }
}

watch(
  () => route.query,
  () => {
    void handleGuideIntent()
  },
  { immediate: true },
)
</script>

<template>
  <div class="panel panel-fill">
    <div class="panel-head br">
      <div class="filters">
        <el-input
          v-model="query.keyword"
          placeholder="搜索学生姓名"
          clearable
          maxlength="20"
          style="width: 200px"
          @input="onFilterInput"
          @clear="onFilterClear"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-select v-model="query.gradeCode" placeholder="全部年级" clearable filterable style="width: 140px" @change="onStatusChange">
          <el-option v-for="opt in gradeOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
        <el-select
          v-model="query.status"
          placeholder="全部状态"
          clearable
          style="width: 130px"
          @change="onStatusChange"
        >
          <el-option v-for="opt in statusOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
        <el-button @click="resetFilters">重置</el-button>
      </div>
      <div class="push"></div>
      <el-button type="primary" :icon="Plus" @click="openAdd">新增学生</el-button>
    </div>

    <div class="table-scroll">
      <el-table :data="list" v-loading="loading" row-key="id" empty-text="暂无学生" height="100%">
      <el-table-column label="姓名" min-width="100">
        <template #default="{ row }">
          <el-button link type="primary" class="link-btn" @click="openDetail(row)">{{ row.name }}</el-button>
        </template>
      </el-table-column>
      <el-table-column label="性别" width="70">
        <template #default="{ row }">{{ row.genderLabel || '—' }}</template>
      </el-table-column>
      <el-table-column label="年级" width="88">
        <template #default="{ row }">{{ row.gradeLabel || '—' }}</template>
      </el-table-column>
      <el-table-column label="收费标准" min-width="170">
        <template #default="{ row }">
          <span v-if="row.prices && row.prices.length > 0" class="num">{{ priceText(row) }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="家长联系人" min-width="150">
        <template #default="{ row }">
          <div>{{ row.parentName || '—' }}</div>
          <div class="cell-sub num">{{ row.parentPhone || '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="就读学校" min-width="120">
        <template #default="{ row }">{{ row.school || '—' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="86">
        <template #default="{ row }">
          <StatusTag kind="student" :code="row.status" :label="row.statusLabel" />
        </template>
      </el-table-column>
      <el-table-column label="操作" width="196" fixed="right">
        <template #default="{ row }">
          <div class="op-links">
            <el-button link type="primary" class="link-btn" @click="openDetail(row)">详情</el-button>
            <span class="op-divider">|</span>
            <el-button link type="primary" class="link-btn" @click="openEdit(row)">编辑</el-button>
            <template v-if="studentMenuItems(row).length > 0">
              <span class="op-divider">|</span>
              <el-dropdown trigger="click" @command="onRowCommand(row, $event)">
                <el-button link type="primary" class="link-btn">
                  更多<el-icon class="more-icon"><ArrowDown /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item v-for="item in studentMenuItems(row)" :key="item.key" :command="item.key">
                      {{ item.label }}
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </template>
          </div>
        </template>
      </el-table-column>
      </el-table>
    </div>

    <div class="panel-foot">
      <el-pagination
        background
        layout="total, sizes, prev, pager, next"
        :total="total"
        :page-sizes="[10, 20, 50]"
        v-model:current-page="page"
        v-model:page-size="size"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </div>
  </div>

  <!-- 新增 / 编辑学生 -->
  <StudentFormDialog v-model="formState.visible" :student-id="formState.studentId" @saved="onFormSaved" />

  <!-- 修改单价 -->
  <StudentPriceDialog
    v-model="priceState.visible"
    :student-id="priceState.student?.id ?? 0"
    :student-name="priceState.student?.name ?? ''"
    :prices="priceState.student?.prices ?? []"
    @saved="onPriceSaved"
  />

  <!-- 状态操作（结课 / 暂停 / 恢复 / 退课 / 复课） -->
  <StudentActionDialog
    v-if="actionState.student && actionState.action"
    v-model="actionState.visible"
    :student="actionState.student"
    :action="actionState.action"
    @success="onActionSuccess"
  />

  <!-- 学生详情抽屉 -->
  <StudentDetailDrawer
    ref="drawerRef"
    v-model="drawerState.visible"
    :student-id="drawerState.studentId"
    @edit="onDrawerEdit"
    @edit-price="onDrawerEditPrice"
  />

  <!-- 退课结算结果 -->
  <WithdrawResultDialog
    v-model="withdrawResult.visible"
    :student-name="withdrawResult.studentName"
    :result="withdrawResult.result"
  />
</template>

<style scoped>
.more-icon {
  margin-left: 2px;
  font-size: 11px;
}
</style>
