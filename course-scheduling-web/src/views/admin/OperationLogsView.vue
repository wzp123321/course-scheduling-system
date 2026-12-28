<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { listGlobalOperationLogs } from '@/api/oplog'
import { cleanParams } from '@/api/request'
import { Download } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import StudentSelect from '@/components/StudentSelect.vue'
import { useEnumsStore } from '@/stores/enums'
import type { OperationLogVO } from '@/types/common'
import { formatOperationExtra } from '@/utils/oplog'
import { exportOperationLogs } from './exports/adminExport'
import StudentDetailDrawer from './students/StudentDetailDrawer.vue'
import LessonDetailDrawer from './lessons/LessonDetailDrawer.vue'
import BillDetailDialog from './billing/BillDetailDialog.vue'
import RefundDetailDialog from './billing/RefundDetailDialog.vue'

/**
 * 全局操作记录（frontend-design §4.9）：
 * 按时间、学生、对象类型、动作、来源端、操作人与备注关键字跨学生筛选，倒序分页；
 * 展示口径与对象详情时间线一致，点击学生或对象跳转既有详情入口。
 */
const enums = useEnumsStore()

const query = reactive({
  dateRange: [] as string[],
  studentId: null as number | null,
  objectType: '',
  action: '',
  sourceClient: '',
  actorId: null as number | null,
  keyword: '',
})

const objectTypeOptions = computed(() => enums.options('objectType'))
const sourceClientOptions = computed(() => enums.options('sourceClient'))
const actionOptions = computed(() =>
  enums
    .items('operationAction')
    .filter((item) => !query.objectType || item.objectType === query.objectType)
    .map((item) => ({ label: item.label, value: item.code })),
)

const page = ref(1)
const size = ref(20)
const total = ref(0)
const list = ref<OperationLogVO[]>([])
const loading = ref(false)

let seq = 0

async function load(): Promise<void> {
  const my = ++seq
  loading.value = true
  try {
    const res = await listGlobalOperationLogs({
      ...cleanParams({
        studentId: query.studentId ?? undefined,
        objectType: query.objectType || undefined,
        action: query.action || undefined,
        sourceClient: query.sourceClient || undefined,
        actorId: query.actorId ?? undefined,
        fromDate: query.dateRange[0] || undefined,
        toDate: query.dateRange[1] || undefined,
        keyword: query.keyword.trim() || undefined,
      }),
      page: page.value,
      size: size.value,
    })
    if (my !== seq) return
    list.value = Array.isArray(res?.list) ? res.list : []
    total.value = typeof res?.total === 'number' ? res.total : list.value.length
  } catch {
    if (my !== seq) return
    // 查询失败清空列表与总数，不保留上一个条件的数据
    list.value = []
    total.value = 0
  } finally {
    if (my === seq) loading.value = false
  }
}

function search(): void {
  page.value = 1
  void load()
}

const exporting = ref(false)
async function onExport(): Promise<void> {
  exporting.value = true
  try {
    const count = await exportOperationLogs({
      ...cleanParams({
        studentId: query.studentId ?? undefined,
        objectType: query.objectType || undefined,
        action: query.action || undefined,
        sourceClient: query.sourceClient || undefined,
        actorId: query.actorId ?? undefined,
        fromDate: query.dateRange[0] || undefined,
        toDate: query.dateRange[1] || undefined,
        keyword: query.keyword.trim() || undefined,
      }),
    })
    ElMessage.success(`已导出 ${count} 条操作记录`)
  } catch {
    // 错误提示由请求层统一弹出
  } finally {
    exporting.value = false
  }
}

function onObjectTypeChange(): void {
  if (query.action && !actionOptions.value.some((item) => item.value === query.action)) {
    query.action = ''
  }
  search()
}

function resetFilters(): void {
  query.dateRange = []
  query.studentId = null
  query.objectType = ''
  query.action = ''
  query.sourceClient = ''
  query.actorId = null
  query.keyword = ''
  search()
}

function onPageChange(next: number): void {
  page.value = next
  void load()
}

function onSizeChange(next: number): void {
  size.value = next
  page.value = 1
  void load()
}

function statusLine(row: OperationLogVO): string {
  if (!row.fromStatusLabel && !row.toStatusLabel) return ''
  return `${row.fromStatusLabel ?? '—'} → ${row.toStatusLabel ?? '—'}`
}

function objectLabel(row: OperationLogVO): string {
  return `${row.objectTypeLabel || row.objectType} #${row.objectId}`
}

function previewUrls(row: OperationLogVO): string[] {
  return (row.attachments ?? []).map((item) => item.url)
}

const studentState = reactive({ visible: false, studentId: null as number | null })
const lessonState = reactive({ visible: false, lessonId: null as number | null })
const billState = reactive({ visible: false, billId: null as number | null })
const refundState = reactive({ visible: false, refundId: null as number | null })

function openStudent(row: OperationLogVO): void {
  studentState.studentId = row.studentId
  studentState.visible = true
}

function hasObjectDetail(row: OperationLogVO): boolean {
  return row.objectType === 'LESSON' || row.objectType === 'BILL' || row.objectType === 'REFUND'
}

function openObject(row: OperationLogVO): void {
  if (!hasObjectDetail(row)) return
  if (row.objectType === 'LESSON') {
    lessonState.lessonId = row.objectId
    lessonState.visible = true
  } else if (row.objectType === 'BILL') {
    billState.billId = row.objectId
    billState.visible = true
  } else if (row.objectType === 'REFUND') {
    refundState.refundId = row.objectId
    refundState.visible = true
  }
}

onMounted(() => {
  void enums.ensureLoaded()
  void load()
})
</script>

<template>
  <div class="panel panel-fill">
    <div class="filters panel-filters">
      <el-date-picker
        v-model="query.dateRange"
        type="daterange"
        value-format="YYYY-MM-DD"
        range-separator="至"
        start-placeholder="开始日期"
        end-placeholder="结束日期"
        class="filter-date"
        clearable
        @change="search"
      />
      <StudentSelect v-model="query.studentId" class="filter-student" @change="search" />
      <el-select
        v-model="query.objectType"
        placeholder="全部对象"
        clearable
        class="filter-select"
        @change="onObjectTypeChange"
      >
        <el-option v-for="opt in objectTypeOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
      </el-select>
      <el-select
        v-model="query.action"
        placeholder="全部动作"
        clearable
        class="filter-select"
        @change="search"
      >
        <el-option v-for="opt in actionOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
      </el-select>
      <el-select
        v-model="query.sourceClient"
        placeholder="全部来源"
        clearable
        class="filter-select"
        @change="search"
      >
        <el-option v-for="opt in sourceClientOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
      </el-select>
      <el-input-number
        v-model="query.actorId"
        :min="1"
        controls-position="right"
        placeholder="操作人 ID"
        class="filter-actor"
        @change="search"
      />
      <el-input
        v-model="query.keyword"
        placeholder="备注关键字"
        clearable
        show-word-limit
        maxlength="100"
        class="filter-keyword"
        @keyup.enter="search"
        @clear="search"
      />
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="resetFilters">重置</el-button>
      <el-button :icon="Download" :loading="exporting" @click="onExport">导出</el-button>
    </div>

    <div class="table-scroll">
      <el-table
        :data="list"
        v-loading="loading"
        row-key="id"
        empty-text="暂无操作记录"
        height="100%"
      >
        <el-table-column label="操作时间" width="165">
          <template #default="{ row }"><span class="num muted">{{ row.createdAt }}</span></template>
        </el-table-column>
        <el-table-column label="学生" width="96">
          <template #default="{ row }">
            <el-button link type="primary" class="link-btn" @click="openStudent(row)">
              {{ row.studentName || '—' }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="对象" width="140">
          <template #default="{ row }">
            <el-button
              v-if="hasObjectDetail(row)"
              link
              type="primary"
              class="link-btn"
              @click="openObject(row)"
            >
              {{ objectLabel(row) }}
            </el-button>
            <span v-else>{{ objectLabel(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="动作" width="150">
          <template #default="{ row }"><span class="cell-strong">{{ row.actionLabel }}</span></template>
        </el-table-column>
        <el-table-column label="状态变化" width="170">
          <template #default="{ row }">{{ statusLine(row) || '—' }}</template>
        </el-table-column>
        <el-table-column label="备注 / 详情" min-width="260">
          <template #default="{ row }">
            <div v-if="row.remark || formatOperationExtra(row)" class="log-detail">
              <span v-if="formatOperationExtra(row)" class="muted">{{ formatOperationExtra(row) }}</span>
              <span v-if="row.remark" class="cell-ellipsis" :title="row.remark">{{ row.remark }}</span>
            </div>
            <span v-else class="muted">—</span>
            <div v-if="(row.attachments ?? []).length > 0" class="log-images">
              <el-image
                v-for="(att, i) in row.attachments"
                :key="att.id"
                :src="att.url"
                fit="cover"
                class="log-img"
                :preview-src-list="previewUrls(row)"
                :initial-index="i"
                preview-teleported
              />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作人 · 来源" width="160">
          <template #default="{ row }">
            <div>{{ row.actorName || '—' }}</div>
            <div class="cell-sub">{{ row.sourceClientLabel }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="92" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" class="link-btn" @click="openStudent(row)">档案</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="panel-foot">
      <el-pagination
        background
        layout="total, sizes, prev, pager, next"
        :total="total"
        :page-sizes="[10, 20, 50, 100]"
        v-model:current-page="page"
        v-model:page-size="size"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </div>
  </div>

  <StudentDetailDrawer v-model="studentState.visible" :student-id="studentState.studentId" />
  <LessonDetailDrawer v-model="lessonState.visible" :lesson-id="lessonState.lessonId" />
  <BillDetailDialog v-model="billState.visible" :bill-id="billState.billId" />
  <RefundDetailDialog v-model="refundState.visible" :refund-id="refundState.refundId" />
</template>

<style scoped>
.panel-filters {
  padding: 10px 16px;
  border-bottom: 1px solid var(--el-border-color-light);
  flex-shrink: 0;
  flex-wrap: wrap;
  gap: 8px;
}
.filter-date {
  width: 240px;
}
.filter-student {
  width: 180px;
}
.filter-select {
  width: 140px;
}
.filter-actor {
  width: 140px;
}
.filter-keyword {
  width: 160px;
}
.log-detail {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.cell-ellipsis {
  display: inline-block;
  max-width: 260px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
}
.cell-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.log-images {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 4px;
}
.log-img {
  width: 40px;
  height: 40px;
  border-radius: var(--el-border-radius-base);
  border: 1px solid var(--el-border-color-light);
  cursor: pointer;
  flex-shrink: 0;
}
</style>
