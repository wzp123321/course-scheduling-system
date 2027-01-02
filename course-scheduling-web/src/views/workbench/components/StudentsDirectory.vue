<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Plus, Search } from '@element-plus/icons-vue'
import { listWorkbenchStudents } from '@/api/workbench'
import type { WorkbenchStudentVO } from '@/types/workbench'
import type { StudentDetailVO } from '@/types/student'
import { shortDate } from '@/utils/date'
import { formatYuan } from '@/utils/money'
import RoleAvatar from '@/components/RoleAvatar.vue'
import { usePagination } from '@/composables/usePagination'
import StudentDetailDrawer from '@/components/student/StudentDetailDrawer.vue'

/** 学生与课程快捷目录：只读查询，档案/排课/状态办理回到管理端既有入口。 */
const router = useRouter()
const DEFAULT_PAGE_SIZE = 10

const keyword = ref('')
const status = ref('')
const error = ref(false)
const drawerVisible = ref(false)
const drawerStudentId = ref<number | null>(null)
let searchTimer: ReturnType<typeof setTimeout> | null = null

const hasFilter = computed(() => keyword.value.trim() !== '' || status.value !== '')

const fetchStudents = async (params: { page: number; size: number }) => {
  const query = {
    keyword: keyword.value.trim() || undefined,
    status: status.value || undefined,
  }
  error.value = false
  try {
    let res = await listWorkbenchStudents({ ...query, ...params })
    // 筛选后页码超出范围时回到有效页，避免停在空页误以为没有数据。
    if (res.list.length === 0 && res.total > 0 && params.page > 1) {
      const lastPage = Math.max(1, Math.ceil(res.total / params.size))
      if (lastPage !== params.page) {
        res = await listWorkbenchStudents({ ...query, page: lastPage, size: params.size })
        pageNo.value = res.page
      }
    }
    return { list: res.list, total: res.total, page: res.page, size: params.size }
  } catch {
    error.value = true
    return { list: [], total: 0, page: params.page, size: params.size }
  }
};

const { page: pageNo, size, total, list: rows, loading, load, search: searchPage, onSizeChange, onPageChange } =
  usePagination<WorkbenchStudentVO>(fetchStudents, { defaultSize: DEFAULT_PAGE_SIZE })

const clearSearchTimer = (): void => {
  if (searchTimer !== null) {
    clearTimeout(searchTimer)
    searchTimer = null
  }
};

const searchNow = (): void => {
  clearSearchTimer()
  void searchPage()
};

const onSearchInput = (): void => {
  clearSearchTimer()
  searchTimer = setTimeout(() => {
    searchTimer = null
    searchNow()
  }, 260)
};

const onSearchClear = (): void => {
  clearSearchTimer()
  keyword.value = ''
  searchNow()
};

const onStatusChange = (): void => {
  clearSearchTimer()
  void searchPage()
};

const retry = (): void => {
  void load()
};

const openProfile = (student: WorkbenchStudentVO): void => {
  drawerStudentId.value = student.id
  drawerVisible.value = true
};

const toAdminStudent = (studentId: number, intent: string): void => {
  void router.push({
    path: '/admin/students',
    query: { intent, studentId: String(studentId) },
  })
};

const onEdit = (student: StudentDetailVO): void => {
  drawerVisible.value = false
  toAdminStudent(student.id, 'edit')
};

const onEditPrice = (student: StudentDetailVO): void => {
  drawerVisible.value = false
  toAdminStudent(student.id, 'price')
};

const goSchedule = (): void => {
  void router.push('/admin/schedule')
};

const goCreate = (): void => {
  void router.push({ path: '/admin/students', query: { intent: 'create' } })
};

const statusTone = (value: string): string => {
  if (value === 'ACTIVE') return 'active'
  if (value === 'PAUSED') return 'paused'
  return 'muted'
};

/** 学生姓名为空时列表文本用占位符，头像仍照常渲染。 */
const studentNameText = (name: string | null | undefined): string => {
  return name?.trim() || '未命名学生'
};

onBeforeUnmount(clearSearchTimer)
void load()
</script>

<template>
  <div class="sd-page">
    <header class="sd-head">
      <div>
        <h1>全部学生</h1>
        <p>共 {{ total }} 位学生 · 按姓名查找，查看学科、收费标准与最近一次课程</p>
      </div>
      <button type="button" class="sd-add" @click="goCreate">
        <el-icon :size="14"><Plus /></el-icon>新增学生
      </button>
    </header>

    <section class="sd-card">
      <div class="sd-toolbar">
        <div class="sd-toolbar-left">
          <el-input
            v-model="keyword"
            class="sd-search"
            placeholder="搜索学生姓名"
            aria-label="搜索学生姓名"
            maxlength="20"
            clearable
            :prefix-icon="Search"
            @input="onSearchInput"
            @clear="onSearchClear"
            @keyup.enter="searchNow"
          />
          <el-select
            v-model="status"
            class="sd-status-select"
            aria-label="按学生状态筛选"
            @change="onStatusChange"
          >
            <el-option label="全部状态" value="" />
            <el-option label="在读" value="ACTIVE" />
            <el-option label="暂停" value="PAUSED" />
            <el-option label="结课" value="CLOSED" />
            <el-option label="退课" value="WITHDRAWN" />
          </el-select>
        </div>
        <span class="sd-toolbar-note">{{ loading ? "正在加载…" : `共 ${total} 位` }}</span>
      </div>

      <div v-if="error" class="sd-error">
        <span>学生目录加载失败，请稍后重试</span>
        <el-button link type="primary" :loading="loading" @click="retry">重试</el-button>
      </div>

      <div v-else v-loading="loading" class="sd-table-wrap">
        <table v-if="rows.length" class="sd-table">
          <colgroup>
            <col style="width: 16%" />
            <col style="width: 17%" />
            <col style="width: 17%" />
            <col style="width: 19%" />
            <col style="width: 9%" />
            <col style="width: 22%" />
          </colgroup>
          <thead>
            <tr>
              <th>学生</th>
              <th>学科</th>
              <th>收费标准</th>
              <th>最近一次已上</th>
              <th>学生状态</th>
              <th class="align-right">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="student in rows" :key="student.id">
              <td>
                <div class="sd-student">
                  <RoleAvatar role="STUDENT" :size="24" :name="student.name" />
                  <strong>{{ studentNameText(student.name) }}</strong>
                </div>
              </td>
              <td>
                <div v-if="student.prices.length" class="sd-subjects">
                  <span v-for="price in student.prices" :key="price.subjectId">{{ price.subjectName }}</span>
                </div>
                <span v-else class="sd-none">—</span>
              </td>
              <td>
                <div v-if="student.prices.length" class="sd-prices">
                  <span v-for="price in student.prices" :key="price.subjectId" class="num">
                    {{ formatYuan(price.unitPrice) }} / 节
                  </span>
                </div>
                <span v-else class="sd-none">—</span>
              </td>
              <td>
                <div v-if="student.lastLessonDate" class="sd-last">
                  <span>{{ shortDate(student.lastLessonDate) }}</span>
                  <span class="sd-last-label">{{ student.lastLessonStatusLabel }}</span>
                </div>
                <span v-else class="sd-none">暂无已上课程</span>
              </td>
              <td>
                <span :class="['sd-state', `is-${statusTone(student.status)}`]">
                  <i />{{ student.statusLabel }}
                </span>
              </td>
              <td>
                <div class="sd-actions">
                  <button type="button" class="sd-action" @click="openProfile(student)">查看档案</button>
                  <button type="button" class="sd-action" @click="goSchedule">排课</button>
                  <button
                    v-if="student.status === 'PAUSED'"
                    type="button"
                    class="sd-action"
                    @click="toAdminStudent(student.id, 'resume')"
                  >
                    复课
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-else-if="!loading" class="sd-empty">
          <p>{{ hasFilter ? "没有匹配的学生" : "还没有学生" }}</p>
          <span>{{ hasFilter ? "换个姓名或状态再试试" : "新增学生后，这里会列出学科与收费信息" }}</span>
        </div>
      </div>

      <div v-if="!error" class="sd-pager">
        <span>共 {{ total }} 位 · 第 {{ pageNo }} 页</span>
        <el-pagination
          v-model:current-page="pageNo"
          v-model:page-size="size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          :disabled="loading"
          background
          layout="total, sizes, prev, pager, next"
          @current-change="onPageChange"
          @size-change="onSizeChange"
        />
      </div>
    </section>

    <StudentDetailDrawer
      v-model="drawerVisible"
      :student-id="drawerStudentId"
      @edit="onEdit"
      @edit-price="onEditPrice"
    />
  </div>
</template>

<style scoped>
.sd-page {
  display: flex;
  height: 100%;
  min-height: 0;
  min-width: 0;
  flex-direction: column;
  gap: 12px;
}
.sd-head {
  display: flex;
  flex-shrink: 0;
  align-items: flex-end;
  justify-content: space-between;
  gap: 24px;
}
.sd-head h1 {
  margin: 0;
  color: var(--wbv-text);
  font-size: var(--wbv-font-2xl);
  font-weight: 650;
  letter-spacing: -0.01em;
  line-height: 1.3;
}
.sd-head p {
  margin: 2px 0 0;
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-sm);
  line-height: 1.5;
}
.sd-add {
  display: inline-flex;
  height: 32px;
  flex: 0 0 auto;
  align-items: center;
  gap: 5px;
  padding: 0 13px;
  border: 1px solid var(--wbv-accent);
  border-radius: 5px;
  background: var(--wbv-accent);
  color: var(--el-color-white);
  font-size: var(--wbv-font-sm);
  cursor: pointer;
  white-space: nowrap;
}
.sd-add:hover {
  background: var(--wbv-accent-hover);
  border-color: var(--wbv-accent-hover);
}
.sd-card {
  display: flex;
  flex-direction: column;
  flex: 1 1 auto;
  min-width: 0;
  min-height: 0;
  border: 1px solid var(--wbv-line);
  border-radius: 8px;
  background: var(--wbv-panel);
  overflow: hidden;
}
.sd-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  min-height: 44px;
  padding: 8px 12px;
}
.sd-toolbar-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.sd-search {
  width: 210px;
  --el-component-size: 28px;
}
.sd-status-select {
  width: 124px;
  --el-component-size: 28px;
}
.sd-toolbar-note {
  flex: 0 0 auto;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
}
.sd-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  margin: 0 12px 10px;
  padding: 10px 14px;
  border: 1px solid var(--el-color-danger-light-7);
  border-radius: 6px;
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
  font-size: var(--wbv-font-sm);
}
.sd-table-wrap {
  flex: 1 1 auto;
  min-height: 0;
  overflow: auto;
}
.sd-table {
  width: 100%;
  min-width: 940px;
  border-collapse: collapse;
  table-layout: fixed;
}
.sd-table th,
.sd-table td {
  padding: 0 12px;
  text-align: left;
}
.sd-table th {
  height: 36px;
  border-top: 1px solid var(--wbv-line-soft);
  border-bottom: 1px solid var(--wbv-line-soft);
  background: var(--wbv-surface);
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
  font-weight: 500;
  white-space: nowrap;
}
.sd-table td {
  padding-top: 8px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--wbv-line-soft);
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-base);
  vertical-align: middle;
}
.sd-table tbody tr:last-child td {
  border-bottom: 0;
}
.sd-table tbody tr:hover td {
  background: var(--wbv-surface);
}
.sd-table .align-right {
  text-align: right;
}
.sd-student {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.sd-student strong {
  overflow: hidden;
  color: var(--wbv-text);
  font-size: var(--wbv-font-base);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sd-subjects,
.sd-prices,
.sd-last {
  display: flex;
  min-width: 0;
  flex-direction: column;
  align-items: flex-start;
  gap: 3px;
}
.sd-subjects span {
  max-width: 100%;
  overflow: hidden;
  padding: 1px 6px;
  border: 1px solid var(--wbv-line);
  border-radius: 3px;
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-xs);
  line-height: 1.45;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sd-prices span {
  color: var(--wbv-text);
  font-size: var(--wbv-font-sm);
  white-space: nowrap;
}
.sd-last {
  font-variant-numeric: tabular-nums;
}
.sd-last > span:first-child {
  color: var(--wbv-text);
  font-size: var(--wbv-font-sm);
}
.sd-last-label {
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
}
.sd-none {
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
}
.sd-state {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: var(--wbv-font-sm);
  white-space: nowrap;
}
.sd-state i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: currentColor;
}
.sd-state.is-active {
  color: var(--el-color-success);
}
.sd-state.is-paused {
  color: var(--el-color-warning);
}
.sd-state.is-muted {
  color: var(--wbv-text-3);
}
.sd-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 4px 10px;
}
.sd-action {
  padding: 2px 0;
  border: 0;
  background: transparent;
  color: var(--wbv-accent);
  font-size: var(--wbv-font-xs);
  cursor: pointer;
  white-space: nowrap;
}
.sd-action:hover {
  color: var(--wbv-accent-hover);
  text-decoration: underline;
  text-underline-offset: 2px;
}
.sd-empty {
  display: flex;
  min-height: 230px;
  align-items: center;
  flex-direction: column;
  justify-content: center;
  gap: 5px;
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-sm);
}
.sd-empty p {
  margin: 0;
  color: var(--wbv-text-2);
  font-size: var(--wbv-font-sm);
}
.sd-pager {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 8px 12px;
  border-top: 1px solid var(--wbv-line-soft);
  color: var(--wbv-text-3);
  font-size: var(--wbv-font-xs);
}
.sd-pager > .el-pagination {
  /* 浮动助手固定在视口右下；分页靠右时留出让位，避免被它挡住。 */
  margin-right: 68px;
}
.sd-add:focus-visible,
.sd-action:focus-visible {
  outline: 2px solid var(--el-color-primary-light-5);
  outline-offset: 2px;
}
@media (max-width: 860px) {
  .sd-head {
    align-items: flex-start;
    flex-direction: column;
    gap: 12px;
  }
  .sd-toolbar {
    align-items: flex-start;
    flex-direction: column;
    gap: 8px;
  }
  .sd-toolbar-left {
    flex-wrap: wrap;
  }
}
</style>
