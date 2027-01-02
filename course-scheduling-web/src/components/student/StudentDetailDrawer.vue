<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { getStudent } from '@/api/student'
import { listStudentOperationLogs } from '@/api/oplog'
import { usePagination } from '@/composables/usePagination'
import type { OperationLogVO } from '@/types/common'
import type { StudentDetailVO } from '@/types/student'
import { formatYuan } from '@/utils/money'
import OperationTimeline from '@/components/OperationTimeline.vue'
import StatusTag from '@/components/StatusTag.vue'
import { billSummaryText, lessonBillingText, lessonDurationText, refundDetailText } from './studentText'
import type { StudentBillRow, StudentLessonRow, StudentRefundRow } from './studentText'
import { listStudentBills, listStudentLessons, listStudentRefunds } from './studentTabs'

/**
 * 学生详情抽屉（frontend-design §4.3.6 / 契约 §5.4、§5.7、§7.1、§9.1、§10.1）：
 * 档案信息 + 收费标准（可改价）+ 课程 + 课次汇总 + 四个只读 tab（课次 / 收费单 / 退费单 / 操作记录）。
 * 打开时加载详情与课次 tab；其余 tab 首次激活时加载，之后由 reload() 统一刷新。
 */
const visible = defineModel<boolean>({ default: false })

const props = withDefaults(
  defineProps<{
    studentId?: number | null
  }>(),
  {
    studentId: null,
  },
)

const emit = defineEmits<{
  (e: 'edit', student: StudentDetailVO): void
  (e: 'edit-price', student: StudentDetailVO): void
  (e: 'add-subject', student: StudentDetailVO): void
}>()

type TabName = 'lessons' | 'bills' | 'refunds' | 'logs'

const tab = ref<TabName>('lessons')
const detail = ref<StudentDetailVO | null>(null)
const detailLoading = ref(false)
const activated = reactive<Record<TabName, boolean>>({
  lessons: false,
  bills: false,
  refunds: false,
  logs: false,
})

let detailSeq = 0

/* ------------------------------ 四个 tab 的分页数据 ------------------------------ */

const {
  page: lessonsPage,
  size: lessonsSize,
  total: lessonsTotal,
  list: lessons,
  loading: lessonsLoading,
  search: searchLessons,
  reload: reloadLessons,
  onPageChange: onLessonsPageChange,
  onSizeChange: onLessonsSizeChange,
} = usePagination<StudentLessonRow>((p) => {
  const id = props.studentId
  if (id === null || id === undefined) return Promise.resolve({ list: [], total: 0, page: p.page, size: p.size })
  return listStudentLessons({ studentId: id, page: p.page, size: p.size })
})

const {
  page: billsPage,
  size: billsSize,
  total: billsTotal,
  list: bills,
  loading: billsLoading,
  search: searchBills,
  reload: reloadBills,
  onPageChange: onBillsPageChange,
  onSizeChange: onBillsSizeChange,
} = usePagination<StudentBillRow>((p) => {
  const id = props.studentId
  if (id === null || id === undefined) return Promise.resolve({ list: [], total: 0, page: p.page, size: p.size })
  return listStudentBills({ studentId: id, page: p.page, size: p.size })
})

const {
  page: refundsPage,
  size: refundsSize,
  total: refundsTotal,
  list: refunds,
  loading: refundsLoading,
  search: searchRefunds,
  reload: reloadRefunds,
  onPageChange: onRefundsPageChange,
  onSizeChange: onRefundsSizeChange,
} = usePagination<StudentRefundRow>((p) => {
  const id = props.studentId
  if (id === null || id === undefined) return Promise.resolve({ list: [], total: 0, page: p.page, size: p.size })
  return listStudentRefunds({ studentId: id, page: p.page, size: p.size })
})

const {
  page: logsPage,
  size: logsSize,
  total: logsTotal,
  list: logs,
  loading: logsLoading,
  search: searchLogs,
  reload: reloadLogs,
  onPageChange: onLogsPageChange,
  onSizeChange: onLogsSizeChange,
} = usePagination<OperationLogVO>((p) => {
  const id = props.studentId
  if (id === null || id === undefined) return Promise.resolve({ list: [], total: 0, page: p.page, size: p.size })
  return listStudentOperationLogs(id, { page: p.page, size: p.size })
})

/* ------------------------------ 加载与刷新 ------------------------------ */

const isTabName = (value: string): value is TabName => {
  return value === 'lessons' || value === 'bills' || value === 'refunds' || value === 'logs'
};

const loadTab = (name: TabName, resetPage: boolean): Promise<void> => {
  switch (name) {
    case 'lessons':
      return resetPage ? searchLessons() : reloadLessons()
    case 'bills':
      return resetPage ? searchBills() : reloadBills()
    case 'refunds':
      return resetPage ? searchRefunds() : reloadRefunds()
    case 'logs':
      return resetPage ? searchLogs() : reloadLogs()
  }
};

const activateTab = (name: TabName): void => {
  if (activated[name]) return
  activated[name] = true
  void loadTab(name, true)
};

const onTabChange = (name: string | number): void => {
  const next = String(name)
  if (!isTabName(next)) return
  tab.value = next
  activateTab(next)
};

/** 刷新学生详情（档案 / 收费标准 / 课程 / 汇总） */
const reloadDetail = async (): Promise<void> => {
  const id = props.studentId
  if (id === null || id === undefined) {
    detail.value = null
    return
  }
  const my = ++detailSeq
  detailLoading.value = true
  try {
    const res = await getStudent(id)
    if (my !== detailSeq) return
    detail.value = res
  } catch {
    // 错误提示已由请求层统一弹出；保留上次数据 / 空态
  } finally {
    if (my === detailSeq) detailLoading.value = false
  }
};

/** 刷新详情与已激活的 tab（编辑 / 改价 / 状态操作成功后由列表页调用） */
// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
async function reload(): Promise<void> {
  const tasks: Array<Promise<void>> = [reloadDetail()]
  if (activated.lessons) tasks.push(reloadLessons())
  if (activated.bills) tasks.push(reloadBills())
  if (activated.refunds) tasks.push(reloadRefunds())
  if (activated.logs) tasks.push(reloadLogs())
  await Promise.all(tasks)
}

const onOpen = (): void => {
  detail.value = null
  tab.value = 'lessons'
  activated.lessons = false
  activated.bills = false
  activated.refunds = false
  activated.logs = false
  activateTab('lessons')
  void reloadDetail()
};

watch([visible, () => props.studentId], ([show, id]) => {
  if (show && id !== null && id !== undefined) onOpen()
})

/* ------------------------------ 展示文案 ------------------------------ */

const summaryText = computed(() => {
  const summary = detail.value?.summary
  if (!summary) return ''
  return `已上 ${summary.taughtCount} 节（完成 ${summary.completedCount} · 部分 ${summary.partialCount}）· 待上 ${summary.pendingCount} 节（暂停待排 ${summary.pausedPendingCount}）· 顺延待排 ${summary.deferredPendingCount} 节 · 有效课次 ${summary.liveLessonCount} 节`
})

defineExpose({ reload, reloadDetail })
</script>

<template>
  <el-drawer v-model="visible" size="600px" :with-header="false">
    <div class="stu-drawer" v-loading="detailLoading">
      <template v-if="detail">
        <div class="drawer-title">
          <span>{{ detail.name }}</span>
          <StatusTag kind="student" :code="detail.status" :label="detail.statusLabel" />
          <span class="push"></span>
          <el-button link type="primary" class="link-btn" @click="emit('edit', detail)">编辑资料</el-button>
          <el-button link class="link-btn" @click="visible = false">关闭</el-button>
        </div>

        <el-descriptions :column="2" border class="stu-desc">
          <el-descriptions-item label="年级">{{ detail.gradeLabel || '—' }}</el-descriptions-item>
          <el-descriptions-item label="在读状态">{{ detail.statusLabel || '—' }}</el-descriptions-item>
          <el-descriptions-item label="性别">{{ detail.genderLabel || '—' }}</el-descriptions-item>
          <el-descriptions-item label="家长联系人">{{ detail.parentName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="家长电话">{{ detail.parentPhone || '—' }}</el-descriptions-item>
          <el-descriptions-item label="就读学校">{{ detail.school || '—' }}</el-descriptions-item>
          <el-descriptions-item label="家庭住址">{{ detail.address || '—' }}</el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{ detail.remark || '—' }}</el-descriptions-item>
          <el-descriptions-item label="收费标准" :span="2">
            <template v-if="detail.prices && detail.prices.length > 0">
              <div v-for="price in detail.prices" :key="price.subjectId" class="stu-line">
                <span>{{ price.subjectName }} <span class="num">{{ formatYuan(price.unitPrice) }}</span>/节</span>
                <el-button link type="primary" class="link-btn" @click="emit('edit-price', detail)">改价</el-button>
              </div>
            </template>
            <span v-else class="muted">—</span>
            <div v-if="detail.status === 'ACTIVE' || detail.status === 'PAUSED'" class="stu-line">
              <span class="muted">需要增加其他学科？</span>
              <el-button link type="primary" class="link-btn" @click="emit('add-subject', detail)">新增学科</el-button>
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="课程" :span="2">
            <template v-if="detail.courses && detail.courses.length > 0">
              <div v-for="course in detail.courses" :key="course.id" class="stu-line">
                <span>{{ course.subjectName }} · {{ course.statusLabel }} · 第 {{ course.round }} 轮</span>
              </div>
            </template>
            <span v-else class="muted">—</span>
          </el-descriptions-item>
        </el-descriptions>

        <div class="hint-box stu-summary">{{ summaryText }}</div>

        <el-tabs v-model="tab" class="stu-tabs" @tab-change="onTabChange">
          <el-tab-pane label="课次" name="lessons">
            <el-table
              :data="lessons"
              v-loading="lessonsLoading"
                           max-height="300"
              row-key="id"
              empty-text="暂无课次"
            >
              <el-table-column label="日期" width="92">
                <template #default="{ row }">
                  <span class="num">{{ row.lessonDate ?? '—' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="时段" width="118">
                <template #default="{ row }">
                  <div class="num">{{ row.slotName }} {{ row.slotStart }}-{{ row.slotEnd }}</div>
                  <el-tag v-if="row.isMakeup" type="warning" effect="light">顺延</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="学科" width="56">
                <template #default="{ row }">{{ row.subjectName }}</template>
              </el-table-column>
              <el-table-column label="状态" width="86">
                <template #default="{ row }">
                  <StatusTag kind="lesson" :code="row.status" :label="row.statusLabel" :paused="row.pausedPending" />
                </template>
              </el-table-column>
              <el-table-column label="时长" width="132">
                <template #default="{ row }">
                  <span class="num">{{ lessonDurationText(row) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="计费归属" min-width="96">
                <template #default="{ row }">
                  <span :class="row.billId ? 'num' : 'muted'">{{ lessonBillingText(row) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="课后记录" width="82">
                <template #default="{ row }">
                  <span class="muted">{{ row.hasNote ? '已有记录' : '—' }}</span>
                </template>
              </el-table-column>
            </el-table>
            <div v-if="lessonsTotal > 0" class="stu-tab-foot">
              <el-pagination
                background
                layout="total, sizes, prev, pager, next"
                :total="lessonsTotal"
                :page-sizes="[10, 20, 50]"
                :current-page="lessonsPage"
                :page-size="lessonsSize"
                @current-change="onLessonsPageChange"
                @size-change="onLessonsSizeChange"
              />
            </div>
          </el-tab-pane>

          <el-tab-pane label="收费单" name="bills">
            <el-table
              :data="bills"
              v-loading="billsLoading"
                           max-height="300"
              row-key="id"
              empty-text="暂无收费单"
            >
              <el-table-column label="月份" width="82">
                <template #default="{ row }">
                  <span class="num">{{ row.month }}</span>
                </template>
              </el-table-column>
              <el-table-column label="明细" min-width="200">
                <template #default="{ row }">
                  <span class="stu-bill-detail">{{ billSummaryText(row) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="金额" width="96" align="right">
                <template #default="{ row }">
                  <span class="cell-strong num">{{ formatYuan(row.totalAmount) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="82">
                <template #default="{ row }">
                  <StatusTag kind="bill" :code="row.status" :label="row.statusLabel" />
                </template>
              </el-table-column>
              <el-table-column label="收款日期" width="98">
                <template #default="{ row }">
                  <span class="num">{{ row.paidDate ?? '—' }}</span>
                </template>
              </el-table-column>
            </el-table>
            <div v-if="billsTotal > 0" class="stu-tab-foot">
              <el-pagination
                background
                layout="total, sizes, prev, pager, next"
                :total="billsTotal"
                :page-sizes="[10, 20, 50]"
                :current-page="billsPage"
                :page-size="billsSize"
                @current-change="onBillsPageChange"
                @size-change="onBillsSizeChange"
              />
            </div>
          </el-tab-pane>

          <el-tab-pane label="退费单" name="refunds">
            <el-table
              :data="refunds"
              v-loading="refundsLoading"
                           max-height="300"
              row-key="id"
              empty-text="暂无退费单"
            >
              <el-table-column label="退费日期" width="98">
                <template #default="{ row }">
                  <span class="num">{{ row.refundDate ?? '—' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="原收费单" width="86">
                <template #default="{ row }">
                  <span class="num">{{ row.billMonth }}</span>
                </template>
              </el-table-column>
              <el-table-column label="明细" min-width="180">
                <template #default="{ row }">
                  <span class="stu-bill-detail">{{ refundDetailText(row) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="金额" width="92" align="right">
                <template #default="{ row }">
                  <span class="cell-strong num">{{ formatYuan(row.totalAmount) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="80">
                <template #default="{ row }">
                  <StatusTag kind="refund" :code="row.status" :label="row.statusLabel" />
                </template>
              </el-table-column>
            </el-table>
            <div v-if="refundsTotal > 0" class="stu-tab-foot">
              <el-pagination
                background
                layout="total, sizes, prev, pager, next"
                :total="refundsTotal"
                :page-sizes="[10, 20, 50]"
                :current-page="refundsPage"
                :page-size="refundsSize"
                @current-change="onRefundsPageChange"
                @size-change="onRefundsSizeChange"
              />
            </div>
          </el-tab-pane>

          <el-tab-pane label="操作记录" name="logs">
            <OperationTimeline :logs="logs" :loading="logsLoading" empty-text="暂无操作记录" />
            <div v-if="logsTotal > 0" class="stu-tab-foot">
              <el-pagination
                background
                layout="total, sizes, prev, pager, next"
                :total="logsTotal"
                :page-sizes="[10, 20, 50]"
                :current-page="logsPage"
                :page-size="logsSize"
                @current-change="onLogsPageChange"
                @size-change="onLogsSizeChange"
              />
            </div>
          </el-tab-pane>
        </el-tabs>
      </template>
      <div v-else-if="!detailLoading" class="empty-line">暂无学生信息</div>
    </div>
  </el-drawer>
</template>

<style scoped>
.stu-drawer {
  min-height: 120px;
}
.stu-desc {
  margin-top: 14px;
}
.stu-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  line-height: 1.9;
}
.stu-summary {
  margin-top: 12px;
  line-height: 1.7;
}
.stu-tabs {
  margin-top: 4px;
}
.stu-bill-detail {
  font-size: 12.5px;
  color: var(--el-text-color-regular);
  line-height: 1.6;
}
.stu-tab-foot {
  display: flex;
  justify-content: flex-end;
  margin-top: 8px;
}
</style>
