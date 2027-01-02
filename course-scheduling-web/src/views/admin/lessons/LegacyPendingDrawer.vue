<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { cleanParams } from '@/api/request'
import { listLegacyPendingLessons } from '@/api/lesson'
import StudentSelect from '@/components/StudentSelect.vue'
import CompleteLessonDialog from '@/components/lesson/CompleteLessonDialog.vue'
import PartialLessonDialog from '@/components/lesson/PartialLessonDialog.vue'
import LeaveLessonDialog from '@/components/lesson/LeaveLessonDialog.vue'
import { usePagination } from '@/composables/usePagination'
import { useSubjectsStore } from '@/stores/subjects'
import type {
  LessonActionTarget,
  LessonLegacyQuery,
  LessonListItemVO,
} from '@/types/lesson'
import { formatMinutes } from '@/utils/duration'

/**
 * 管理端历史遗留待上课入口：跨月份列出早于上月、仍为待上课且未暂停待排的课次。
 * 补录复用工作台的完成 / 部分上课 / 请假弹窗，并以显式 mode 区分提交接口。
 */
const visible = defineModel<boolean>({ default: false })

const emit = defineEmits<{
  (e: 'changed'): void
}>()

const subjectsStore = useSubjectsStore()
const query = reactive({
  studentId: null as number | null,
  subjectId: null as number | null,
  keyword: '',
})
const subjectOptions = computed(() => subjectsStore.all.map((s) => ({ label: s.name, value: s.id })))
const loadError = ref(false)

const { page, size, total, list, loading, search, reload, onSizeChange, onPageChange } =
  usePagination<LessonListItemVO>(async (p) => {
    try {
      loadError.value = false
      return await listLegacyPendingLessons(
        cleanParams({
          studentId: query.studentId ?? undefined,
          subjectId: query.subjectId ?? undefined,
          keyword: query.keyword.trim() || undefined,
          page: p.page,
          size: p.size,
        }) as LessonLegacyQuery,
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

const retry = (): void => {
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

type BackfillAct = 'COMPLETED' | 'PARTIAL' | 'LEAVE'
const backfill = reactive<{
  visible: boolean
  act: BackfillAct | null
  target: LessonActionTarget | null
}>({
  visible: false,
  act: null,
  target: null,
})

const toActionTarget = (row: LessonListItemVO): LessonActionTarget => {
  return {
    lessonId: row.id,
    studentId: row.studentId,
    studentName: row.studentName,
    subjectId: row.subjectId,
    subjectName: row.subjectName,
    lessonDate: row.lessonDate,
    slotName: row.slotName,
    slotStart: row.slotStart,
    slotEnd: row.slotEnd,
    plannedMinutes: row.plannedMinutes,
  }
};

const openBackfill = (row: LessonListItemVO, act: BackfillAct): void => {
  backfill.act = act
  backfill.target = toActionTarget(row)
  backfill.visible = true
};

const onBackfillFinished = (): void => {
  backfill.visible = false
  emit('changed')
  void reload()
};
</script>

<template>
  <el-drawer v-model="visible" title="历史遗留待上课" size="900px" append-to-body>
    <div class="legacy-drawer">
      <div class="legacy-hint">
        仅含早于上月的待上课次；补录不修改已生成收费单
      </div>

      <div class="legacy-filters">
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

      <div class="legacy-body">
        <div v-if="loadError && list.length === 0" class="legacy-error">
          <span>历史遗留待上课加载失败，请稍后重试</span>
          <el-button link type="primary" @click="retry">重试</el-button>
        </div>
        <el-table
          v-else
          v-loading="loading"
          :data="list"
          row-key="id"
          empty-text="暂无历史遗留待上课"
          height="100%"
        >
          <el-table-column label="日期" width="112">
            <template #default="{ row }">
              <span class="num">{{ row.lessonDate ?? '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="时段" width="140">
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
          <el-table-column label="计划时长" width="112">
            <template #default="{ row }"><span class="num">{{ formatMinutes(row.plannedMinutes) }}</span></template>
          </el-table-column>
          <el-table-column label="操作" min-width="216" fixed="right">
            <template #default="{ row }">
              <div class="op-links">
                <el-button link type="primary" class="link-btn" @click="openBackfill(row, 'COMPLETED')">
                  补录完成
                </el-button>
                <span class="op-divider">|</span>
                <el-button link type="primary" class="link-btn" @click="openBackfill(row, 'PARTIAL')">
                  补录部分
                </el-button>
                <span class="op-divider">|</span>
                <el-button link type="primary" class="link-btn" @click="openBackfill(row, 'LEAVE')">
                  补录请假
                </el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div class="legacy-foot">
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

    <CompleteLessonDialog
      v-if="backfill.act === 'COMPLETED'"
      v-model="backfill.visible"
      mode="legacy-backfill"
      :lesson="backfill.target"
      @success="onBackfillFinished"
      @invalidated="onBackfillFinished"
    />
    <PartialLessonDialog
      v-if="backfill.act === 'PARTIAL'"
      v-model="backfill.visible"
      mode="legacy-backfill"
      :lesson="backfill.target"
      @success="onBackfillFinished"
      @invalidated="onBackfillFinished"
    />
    <LeaveLessonDialog
      v-if="backfill.act === 'LEAVE'"
      v-model="backfill.visible"
      mode="legacy-backfill"
      :lesson="backfill.target"
      @success="onBackfillFinished"
      @invalidated="onBackfillFinished"
    />
  </el-drawer>
</template>

<style scoped>
.legacy-drawer {
  display: flex;
  flex-direction: column;
  height: 100%;
  gap: 10px;
}
.legacy-hint {
  color: var(--el-text-color-secondary);
  font-size: 12.5px;
  line-height: 1.6;
}
.legacy-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.legacy-body {
  flex: 1;
  min-height: 0;
}
.legacy-error {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 100%;
  color: var(--el-text-color-secondary);
}
.legacy-foot {
  display: flex;
  justify-content: flex-end;
  padding-top: 4px;
}
</style>
