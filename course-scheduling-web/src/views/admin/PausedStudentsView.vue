<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { listStudents, getStudent } from '@/api/student'
import StudentActionDialog from './students/StudentActionDialog.vue'
import { usePagination } from '@/composables/usePagination'
import type { StudentListItemVO, StudentSummaryVO } from '@/types/student'

/**
 * 停课与待复课：集中查看当前教师名下暂停学生及其暂停待排、顺延待排数量，
 * 并可直接办理恢复。恢复后暂停待排课次转入顺延待补，由排课页补上。
 */
const keyword = ref('')
const summaries = ref<Record<number, StudentSummaryVO>>({})

const loadSummaries = async (rows: StudentListItemVO[]): Promise<void> => {
  const entries = await Promise.all(
    rows.map(async (row) => {
      try {
        const detail = await getStudent(row.id)
        return [row.id, detail.summary] as const
      } catch {
        return null
      }
    }),
  )
  const next: Record<number, StudentSummaryVO> = {}
  for (const entry of entries) {
    if (entry) next[entry[0]] = entry[1]
  }
  summaries.value = next
};

const { page, size, total, list, loading, search, onSizeChange, onPageChange } =
  usePagination<StudentListItemVO>(async (p) => {
    const res = await listStudents({
      status: 'PAUSED',
      keyword: keyword.value.trim() || undefined,
      page: p.page,
      size: p.size,
    })
    void loadSummaries(res.list)
    return res
  })

const actionState = reactive<{ visible: boolean; student: StudentListItemVO | null }>({
  visible: false,
  student: null,
})

const openResume = (row: StudentListItemVO): void => {
  actionState.student = row
  actionState.visible = true
};

const onResumed = (): void => {
  actionState.visible = false
  void search()
};

const onSearch = (): void => {
  void search()
};

onMounted(() => {
  void search()
})
</script>

<template>
  <div class="panel panel-fill">
    <div class="panel-head br">
      <div class="filters">
        <el-input
          v-model="keyword"
          placeholder="学生姓名"
          maxlength="20"
          clearable
          style="width: 180px"
          @change="onSearch"
          @clear="onSearch"
        />
        <el-button type="primary" @click="onSearch">查询</el-button>
        <span class="muted paused-tip">暂停不退款，恢复后转入顺延待补</span>
      </div>
    </div>

    <div class="table-scroll">
      <el-table :data="list" v-loading="loading" row-key="id" empty-text="暂无停课学生" height="100%">
        <el-table-column type="index" label="序号" width="60" align="center" />
        <el-table-column label="学生" width="120">
          <template #default="{ row }"><span class="cell-strong">{{ row.name }}</span></template>
        </el-table-column>
        <el-table-column label="年级" width="100">
          <template #default="{ row }">{{ row.gradeLabel }}</template>
        </el-table-column>
        <el-table-column label="家长电话" min-width="140">
          <template #default="{ row }"><span class="num">{{ row.parentPhone || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="待复课课次" min-width="210">
          <template #default="{ row }">
            <span v-if="summaries[row.id]" class="num">
              暂停待排 {{ summaries[row.id].pausedPendingCount }} 节 · 顺延待排 {{ summaries[row.id].deferredPendingCount }} 节
            </span>
            <span v-else class="muted">统计中…</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" min-width="160" fixed="right">
          <template #default="{ row }">
            <div class="op-links">
              <el-button
                link
                type="primary"
                class="link-btn"
                @click="$router.push({ name: 'admin-students', query: { studentId: row.id } })"
              >
                查看详情
              </el-button>
              <span class="op-divider">|</span>
              <el-button link type="primary" class="link-btn" @click="openResume(row)">恢复上课</el-button>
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

    <StudentActionDialog
      v-if="actionState.student"
      v-model="actionState.visible"
      :student="actionState.student"
      action="resume"
      @success="onResumed"
    />
  </div>
</template>

<style scoped>
.paused-tip {
  font-size: 12px;
  line-height: 1.5;
}
</style>
