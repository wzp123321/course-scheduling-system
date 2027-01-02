<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { cleanParams } from '@/api/request'
import { getLesson, listLessons } from '@/api/lesson'
import StudentSelect from '@/components/StudentSelect.vue'
import LessonDetailDrawer from './LessonDetailDrawer.vue'
import { usePagination } from '@/composables/usePagination'
import { useAuthStore } from '@/stores/auth'
import { useSubjectsStore } from '@/stores/subjects'
import type { LessonListItemVO } from '@/types/lesson'
import { currentMonth, nextMonth } from '@/utils/date'
import { formatMinutes } from '@/utils/duration'
import { saveScheduleSelection } from '../schedule/scheduleSelection'

/**
 * 顺延待补记录管理：集中查询全部未补记录（跨原月份、分页），并可直接跳转排课或查看原课次。
 * 补课仍在排课页完成，保持账务与占用校验统一。
 */
const visible = defineModel<boolean>({ default: false })

const router = useRouter()
const auth = useAuthStore()
const subjectsStore = useSubjectsStore()
const query = reactive({
  studentId: null as number | null,
  subjectId: null as number | null,
  keyword: '',
})
const subjectOptions = computed(() => subjectsStore.all.map((s) => ({ label: s.name, value: s.id })))
const loadError = ref(false)

const { page, size, total, list, loading, search, onSizeChange, onPageChange } =
  usePagination<LessonListItemVO>(async (p) => {
    try {
      loadError.value = false
      return await listLessons(
        cleanParams({
          status: 'DEFERRED_PENDING',
          studentId: query.studentId ?? undefined,
          subjectId: query.subjectId ?? undefined,
          keyword: query.keyword.trim() || undefined,
          page: p.page,
          size: p.size,
        }) as Parameters<typeof listLessons>[0],
      )
    } catch (err) {
      loadError.value = true
      throw err
    }
  })

const onFilterChange = (): void => {
  void search()
};

const resetFilters = (): void => {
  query.studentId = null
  query.subjectId = null
  query.keyword = ''
  void search()
};

watch(
  visible,
  (show) => {
    if (!show) return
    void subjectsStore.loadAll()
    void search()
  },
  { immediate: true },
)

const sourceId = ref<number | null>(null)
const sourceLoading = ref(false)

const openSource = async (row: LessonListItemVO): Promise<void> => {
  let id = row.originLessonId
  if ((id === null || id === undefined) && row.isMakeup) {
    sourceLoading.value = true
    try {
      const detail = await getLesson(row.id)
      id = detail.originLessonId
    } catch {
      return
    } finally {
      sourceLoading.value = false
    }
  }
  if (id !== null && id !== undefined) sourceId.value = id
};

const goSchedule = (row: LessonListItemVO): void => {
  const teacherId = auth.teacher?.id
  if (teacherId) {
    saveScheduleSelection(teacherId, { month: nextMonth(currentMonth()), subjectId: row.subjectId })
  }
  visible.value = false
  void router.push({
    name: 'admin-schedule',
    query: { subjectId: String(row.subjectId), month: nextMonth(currentMonth()) },
  })
};
</script>

<template>
  <el-drawer v-model="visible" title="顺延待补记录" size="900px" append-to-body>
    <div class="deferred-drawer">
      <div class="deferred-hint">
        补课请到对应学科排课页把卡片拖入日期并保存，此处仅查看
      </div>
      <div class="deferred-filters">
        <StudentSelect v-model="query.studentId" style="width: 150px" @change="onFilterChange" />
        <el-select
          v-model="query.subjectId"
          placeholder="全部学科"
          clearable
          style="width: 118px"
          @change="onFilterChange"
        >
          <el-option v-for="opt in subjectOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
        <el-input
          v-model="query.keyword"
          placeholder="学生姓名"
          maxlength="20"
          clearable
          style="width: 140px"
          @change="onFilterChange"
          @clear="onFilterChange"
        />
        <el-button @click="resetFilters">重置</el-button>
      </div>

      <div class="deferred-body">
        <div v-if="loadError && list.length === 0" class="deferred-error">
          <span>顺延待补记录加载失败，请稍后重试</span>
          <el-button link type="primary" @click="search">重试</el-button>
        </div>
        <el-table
          v-else
          v-loading="loading || sourceLoading"
          :data="list"
          row-key="id"
          empty-text="暂无顺延待补记录"
          height="100%"
        >
          <el-table-column label="原上课日期" width="116">
            <template #default="{ row }">
              <span class="num">{{ row.originLessonDate ?? row.deferredFromDate ?? '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="原时段" width="146">
            <template #default="{ row }">
              <div class="num">{{ row.slotName }}</div>
              <div class="cell-sub num">{{ row.slotStart }}-{{ row.slotEnd }}</div>
            </template>
          </el-table-column>
          <el-table-column label="学生" width="96">
            <template #default="{ row }"><span class="cell-strong">{{ row.studentName }}</span></template>
          </el-table-column>
          <el-table-column label="学科" width="76">
            <template #default="{ row }">{{ row.subjectName }}</template>
          </el-table-column>
          <el-table-column label="计划时长" width="108">
            <template #default="{ row }"><span class="num">{{ formatMinutes(row.plannedMinutes) }}</span></template>
          </el-table-column>
          <el-table-column label="计费归属" min-width="130">
            <template #default="{ row }">
              <span :class="row.billId ? 'num' : 'muted'">
                {{ row.billId ? `${row.billMonth ?? '—'} 收费单 · 顺延继承` : '未计费' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="操作" min-width="180" fixed="right">
            <template #default="{ row }">
              <div class="op-links">
                <el-button link type="primary" class="link-btn" @click="openSource(row)">查看原课次</el-button>
                <span class="op-divider">|</span>
                <el-button link type="primary" class="link-btn" @click="goSchedule(row)">去排课</el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div class="deferred-foot">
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

    <LessonDetailDrawer
      :model-value="sourceId !== null"
      :lesson-id="sourceId"
      @update:model-value="(open) => { if (!open) sourceId = null }"
    />
  </el-drawer>
</template>

<style scoped>
.deferred-drawer {
  display: flex;
  flex-direction: column;
  height: 100%;
  gap: 10px;
}
.deferred-hint {
  color: var(--el-text-color-secondary);
  font-size: 12.5px;
  line-height: 1.6;
}
.deferred-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.deferred-body {
  flex: 1;
  min-height: 0;
}
.deferred-error {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 100%;
  color: var(--el-text-color-secondary);
}
.deferred-foot {
  display: flex;
  justify-content: flex-end;
  padding-top: 4px;
}
</style>
