<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useSubjectsStore } from '@/stores/subjects'
import { formatPriceRange } from '@/utils/money'

/**
 * 学科管理（只读，frontend-design §4.4 / 契约 §4.1）：
 * 学科由系统统一开通（当前仅语文），本页不提供任何新增 / 编辑 / 删除 / 停用入口。
 */
const subjectsStore = useSubjectsStore()
const rows = computed(() => subjectsStore.all)
const loading = ref(false)

async function load(): Promise<void> {
  loading.value = true
  try {
    await subjectsStore.loadAll(true)
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void load()
})
</script>

<template>
  <div class="panel panel-fill">
    <div class="panel-head br">
      <div class="panel-title-wrap">
        <span class="panel-title">学科列表</span>
        <span class="panel-sub">当前仅开设语文；学科由系统统一开通，暂不支持在此增删改</span>
      </div>
    </div>
    <div class="table-scroll">
      <el-table :data="rows" v-loading="loading" row-key="id" empty-text="暂无学科" height="100%">
      <el-table-column label="学科" width="150">
        <template #default="{ row }">
          <span class="cell-strong">{{ row.name }}</span>
        </template>
      </el-table-column>
      <el-table-column label="启用状态" width="110">
        <template #default="{ row }">
          <el-tag :type="row.enabled ? 'success' : 'info'" effect="light">
            {{ row.enabled ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="sortOrder" label="排序" width="90" />
      <el-table-column label="开课学生" width="110">
        <template #default="{ row }">
          <span class="num">{{ row.studentCount }} 人</span>
        </template>
      </el-table-column>
      <el-table-column label="收费区间（元/节）" min-width="180">
        <template #default="{ row }">
          <span class="num">{{ formatPriceRange(row.priceMin, row.priceMax) }}</span>
        </template>
      </el-table-column>
      </el-table>
    </div>
  </div>
</template>
