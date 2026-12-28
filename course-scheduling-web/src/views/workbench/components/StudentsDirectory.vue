<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowLeft, ArrowRight, Plus, Search } from '@element-plus/icons-vue'
import { listWorkbenchStudents } from '@/api/workbench'
import type { WorkbenchStudentVO } from '@/types/workbench'
import type { StudentDetailVO } from '@/types/student'
import { shortDate } from '@/utils/date'
import { formatYuan } from '@/utils/money'
import StudentDetailDrawer from '@/views/admin/students/StudentDetailDrawer.vue'

/** 学生与课程快捷目录：只读查询，档案/排课/状态办理回到管理端既有入口。 */
const router = useRouter()
const PAGE_SIZE = 10

const keyword = ref('')
const status = ref('')
const pageNo = ref(1)
const total = ref(0)
const rows = ref<WorkbenchStudentVO[]>([])
const loading = ref(false)
const error = ref(false)
const drawerVisible = ref(false)
const drawerStudentId = ref<number | null>(null)
let seq = 0
let searchTimer: ReturnType<typeof setTimeout> | null = null

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / PAGE_SIZE)))
const hasFilter = computed(() => keyword.value.trim() !== '' || status.value !== '')

async function load(page = pageNo.value): Promise<void> {
  const nextPage = Math.max(1, page)
  const current = ++seq
  loading.value = true
  error.value = false
  try {
    const res = await listWorkbenchStudents({
      keyword: keyword.value.trim() || undefined,
      status: status.value || undefined,
      page: nextPage,
      size: PAGE_SIZE,
    })
    if (current !== seq) return
    // 筛选后页码超出范围时回到有效页，避免停在空页误以为没有数据。
    if (res.list.length === 0 && res.total > 0 && nextPage > 1) {
      const lastPage = Math.max(1, Math.ceil(res.total / PAGE_SIZE))
      if (lastPage !== nextPage) {
        await load(lastPage)
        return
      }
    }
    rows.value = res.list
    total.value = res.total
    pageNo.value = res.page
  } catch {
    if (current === seq) error.value = true
  } finally {
    if (current === seq) loading.value = false
  }
}

function clearSearchTimer(): void {
  if (searchTimer !== null) {
    clearTimeout(searchTimer)
    searchTimer = null
  }
}

function searchNow(): void {
  clearSearchTimer()
  pageNo.value = 1
  void load(1)
}

function onSearchInput(): void {
  clearSearchTimer()
  searchTimer = setTimeout(() => {
    searchTimer = null
    searchNow()
  }, 260)
}

function onSearchClear(): void {
  clearSearchTimer()
  keyword.value = ''
  searchNow()
}

function onStatusChange(): void {
  clearSearchTimer()
  pageNo.value = 1
  void load(1)
}

function retry(): void {
  void load(pageNo.value)
}

function openProfile(student: WorkbenchStudentVO): void {
  drawerStudentId.value = student.id
  drawerVisible.value = true
}

function toAdminStudent(studentId: number, intent: string): void {
  void router.push({
    path: '/admin/students',
    query: { intent, studentId: String(studentId) },
  })
}

function onEdit(student: StudentDetailVO): void {
  drawerVisible.value = false
  toAdminStudent(student.id, 'edit')
}

function onEditPrice(student: StudentDetailVO): void {
  drawerVisible.value = false
  toAdminStudent(student.id, 'price')
}

function goSchedule(): void {
  void router.push('/admin/schedule')
}

function goCreate(): void {
  void router.push({ path: '/admin/students', query: { intent: 'create' } })
}

function statusTone(value: string): string {
  if (value === 'ACTIVE') return 'active'
  if (value === 'PAUSED') return 'paused'
  return 'muted'
}

onBeforeUnmount(clearSearchTimer)
void load(1)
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
            size="small"
            placeholder="搜索学生姓名"
            aria-label="搜索学生姓名"
            clearable
            :prefix-icon="Search"
            @input="onSearchInput"
            @clear="onSearchClear"
            @keyup.enter="searchNow"
          />
          <el-select
            v-model="status"
            class="sd-status-select"
            size="small"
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
        <button type="button" class="sd-retry" :disabled="loading" @click="retry">重试</button>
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
                  <span class="sd-avatar">{{ student.name.slice(0, 1) }}</span>
                  <strong>{{ student.name }}</strong>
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
        <div class="sd-pager-btns">
          <button
            type="button"
            class="sd-page-btn"
            aria-label="上一页"
            :disabled="pageNo <= 1 || loading"
            @click="load(pageNo - 1)"
          >
            <el-icon><ArrowLeft /></el-icon>
          </button>
          <span class="sd-page-current">{{ pageNo }}</span>
          <button
            type="button"
            class="sd-page-btn"
            aria-label="下一页"
            :disabled="pageNo >= totalPages || loading"
            @click="load(pageNo + 1)"
          >
            <el-icon><ArrowRight /></el-icon>
          </button>
        </div>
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
  min-width: 0;
  flex-direction: column;
  gap: 18px;
}
.sd-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 24px;
}
.sd-head h1 {
  margin: 0;
  color: var(--wbv-text, #252a31);
  font-size: 22px;
  font-weight: 650;
  letter-spacing: -0.01em;
  line-height: 1.3;
}
.sd-head p {
  margin: 6px 0 0;
  color: var(--wbv-text-2, #656c75);
  font-size: 12px;
  line-height: 1.5;
}
.sd-add {
  display: inline-flex;
  height: 32px;
  flex: 0 0 auto;
  align-items: center;
  gap: 5px;
  padding: 0 13px;
  border: 1px solid #255fbf;
  border-radius: 5px;
  background: #255fbf;
  color: #fff;
  font-size: 12px;
  cursor: pointer;
  white-space: nowrap;
}
.sd-add:hover {
  background: #1f52a6;
  border-color: #1f52a6;
}
.sd-card {
  min-width: 0;
  border: 1px solid var(--wbv-line, #e7e5df);
  border-radius: 8px;
  background: var(--wbv-panel, #fff);
  overflow: hidden;
}
.sd-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  min-height: 58px;
  padding: 12px 20px;
}
.sd-toolbar-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.sd-search {
  width: 210px;
}
.sd-search :deep(.el-input__wrapper),
.sd-status-select :deep(.el-select__wrapper) {
  min-height: 28px;
  box-shadow: 0 0 0 1px var(--wbv-line, #e7e5df) inset;
  background: #fff;
}
.sd-status-select {
  width: 124px;
}
.sd-toolbar-note {
  flex: 0 0 auto;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
}
.sd-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  margin: 0 20px 16px;
  padding: 10px 14px;
  border: 1px solid #ead0d4;
  border-radius: 6px;
  background: #fff8f8;
  color: #a34454;
  font-size: 12px;
}
.sd-retry {
  padding: 2px 4px;
  border: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  font-weight: 600;
  cursor: pointer;
}
.sd-table-wrap {
  min-height: 220px;
  overflow-x: auto;
}
.sd-table {
  width: 100%;
  min-width: 860px;
  border-collapse: collapse;
  table-layout: fixed;
}
.sd-table th,
.sd-table td {
  padding: 0 15px;
  text-align: left;
}
.sd-table th {
  height: 38px;
  border-top: 1px solid var(--wbv-line-soft, #efede8);
  border-bottom: 1px solid var(--wbv-line-soft, #efede8);
  background: #fbfbf8;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  font-weight: 500;
  white-space: nowrap;
}
.sd-table td {
  padding-top: 11px;
  padding-bottom: 11px;
  border-bottom: 1px solid var(--wbv-line-soft, #efede8);
  color: var(--wbv-text-2, #656c75);
  font-size: 12px;
  vertical-align: middle;
}
.sd-table tbody tr:last-child td {
  border-bottom: 0;
}
.sd-table tbody tr:hover td {
  background: #fbfbf8;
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
.sd-avatar {
  display: inline-grid;
  width: 26px;
  height: 26px;
  flex: 0 0 auto;
  place-items: center;
  border-radius: 50%;
  background: #e9ebee;
  color: #68717d;
  font-size: 10px;
  font-weight: 600;
}
.sd-student strong {
  overflow: hidden;
  color: var(--wbv-text, #252a31);
  font-size: 12px;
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
  border: 1px solid #e3e5e9;
  border-radius: 3px;
  color: var(--wbv-text-2, #656c75);
  font-size: 11px;
  line-height: 1.45;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sd-prices span {
  color: var(--wbv-text, #252a31);
  font-size: 12px;
  white-space: nowrap;
}
.sd-last {
  font-variant-numeric: tabular-nums;
}
.sd-last > span:first-child {
  color: var(--wbv-text, #252a31);
  font-size: 12px;
}
.sd-last-label {
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
}
.sd-none {
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
}
.sd-state {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  white-space: nowrap;
}
.sd-state i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: currentColor;
}
.sd-state.is-active {
  color: #3f7a58;
}
.sd-state.is-paused {
  color: #a55a00;
}
.sd-state.is-muted {
  color: var(--wbv-text-3, #9a9b96);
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
  color: #255fbf;
  font-size: 11px;
  cursor: pointer;
  white-space: nowrap;
}
.sd-action:hover {
  color: #1d4b9b;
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
  color: var(--wbv-text-3, #9a9b96);
  font-size: 12px;
}
.sd-empty p {
  margin: 0;
  color: var(--wbv-text-2, #656c75);
  font-size: 13px;
}
.sd-pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 13px 20px;
  border-top: 1px solid var(--wbv-line-soft, #efede8);
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
}
.sd-pager-btns {
  display: flex;
  align-items: center;
  gap: 6px;
  /* 浮动助手固定在视口右下；为翻页按钮留出让位，避免被它挡住。 */
  margin-right: 68px;
}
.sd-page-btn {
  display: inline-grid;
  width: 25px;
  height: 25px;
  padding: 0;
  place-items: center;
  border: 1px solid var(--wbv-line, #e7e5df);
  border-radius: 4px;
  background: #fff;
  color: var(--wbv-text-2, #656c75);
  cursor: pointer;
}
.sd-page-btn:disabled {
  opacity: 0.4;
  cursor: default;
}
.sd-page-current {
  display: inline-grid;
  width: 25px;
  height: 25px;
  place-items: center;
  border-radius: 4px;
  background: #eaf0fb;
  color: #255fbf;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}
.sd-add:focus-visible,
.sd-action:focus-visible,
.sd-page-btn:focus-visible {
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
