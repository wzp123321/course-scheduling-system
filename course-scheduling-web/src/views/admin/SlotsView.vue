<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import { useRoute, useRouter } from 'vue-router'
import { deleteSlot, listSlots, sortSlots } from '@/api/slot'
import type { SlotVO } from '@/types/slot'
import { formatMinutes } from '@/utils/duration'
import { singleQueryValue, stripGuideQuery } from '@/utils/agent'
import SlotFormDialog from './slots/SlotFormDialog.vue'
import { useAgentContextStore } from '@/stores/agentContext'

/**
 * 时段模板（frontend-design §4.5.1 / 契约 §6）：
 * 列表展示名称、起止时间、计划时长（服务端推导）、排序；支持新增 / 编辑 / 删除 / 上移下移排序。
 * 修改只影响以后排课，已排课次保留当时的时间快照。
 */
const slots = ref<SlotVO[]>([])
const loading = ref(false)
const sorting = ref(false)
const formState = reactive<{ visible: boolean; slot: SlotVO | null }>({
  visible: false,
  slot: null,
})
const agentContext = useAgentContextStore()
const CONTEXT_OWNER = 'admin-slots'
onBeforeUnmount(() => agentContext.clearPageContext(CONTEXT_OWNER))

// ------------------------------ 助手：引导 intent（§10.6.2） ------------------------------
const route = useRoute()
const router = useRouter()

/** `SLOT_MANAGE` 只定位到时段模板原页面：无目标 ID，不自动打开弹窗或提交 */
async function consumeSlotGuide(): Promise<void> {
  if (singleQueryValue(route.query.intent) !== 'slots') return
  const rest = stripGuideQuery(route.query as Record<string, unknown>, ['intent'])
  await router.replace({ path: route.path, query: rest, hash: route.hash })
}

watch(
  () => route.query.intent,
  () => {
    void consumeSlotGuide()
  },
  { immediate: true },
)

async function load(): Promise<void> {
  loading.value = true
  try {
    slots.value = (await listSlots()) ?? []
  } catch {
    // 请求层已提示；保留上次数据 / 空态
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  agentContext.setPageContext(CONTEXT_OWNER, { routeName: 'admin-slots' })
  void load()
})

function openAdd(): void {
  formState.slot = null
  formState.visible = true
}

function openEdit(row: SlotVO): void {
  formState.slot = row
  formState.visible = true
}

function onSaved(): void {
  void load()
}

/** 上移 / 下移：乐观更新 → PUT /api/slots/sort 提交完整 ID 排列 → 以后端返回顺序为准；失败回滚 */
async function move(index: number, delta: number): Promise<void> {
  if (sorting.value) return
  const target = index + delta
  if (index < 0 || index >= slots.value.length) return
  if (target < 0 || target >= slots.value.length) return

  const previous = slots.value.slice()
  const next = slots.value.slice()
  const [moved] = next.splice(index, 1)
  if (!moved) return
  next.splice(target, 0, moved)
  slots.value = next

  sorting.value = true
  try {
    const res = await sortSlots({ slotIds: next.map((slot) => slot.id) })
    slots.value = res ?? next
    ElMessage.success('排序已更新')
  } catch {
    // 失败：回滚本地顺序，并重新拉取服务端顺序同步（错误由请求层统一提示）
    slots.value = previous
    await load()
  } finally {
    sorting.value = false
  }
}

async function onDelete(row: SlotVO): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除时段「${row.name}」后将不再出现在排课网格；已排课次保留原时段快照，不受影响。是否继续？`,
      '删除时段',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteSlot(row.id)
    ElMessage.success('已删除时段')
    await load()
  } catch {
    // 请求层已提示（如 40401 对象不存在）
  }
}
</script>

<template>
  <div class="panel panel-fill">
    <div class="panel-head br">
      <div class="panel-title-wrap">
        <span class="panel-title">时段模板</span>
        <span class="panel-sub">月历列头使用的时段；修改只影响以后排课，已排课次保留当时的时间快照</span>
      </div>
      <div class="push"></div>
      <el-button type="primary" :icon="Plus" @click="openAdd">新增时段</el-button>
    </div>
    <div class="table-scroll">
      <el-table :data="slots" v-loading="loading" row-key="id" empty-text="暂无时段模板，请点击「新增时段」" height="100%">
      <el-table-column label="时段名称" min-width="140">
        <template #default="{ row }">
          <span class="cell-strong">{{ row.name }}</span>
        </template>
      </el-table-column>
      <el-table-column label="开始时间" width="120">
        <template #default="{ row }">
          <span class="num">{{ row.startTime }}</span>
        </template>
      </el-table-column>
      <el-table-column label="结束时间" width="120">
        <template #default="{ row }">
          <span class="num">{{ row.endTime }}</span>
        </template>
      </el-table-column>
      <el-table-column label="计划时长" width="140">
        <template #default="{ row }">
          <span class="num">{{ formatMinutes(row.plannedMinutes) }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="sortOrder" label="排序" width="90" />
      <el-table-column label="操作" width="200">
        <template #default="{ row, $index }">
          <div class="op-links">
            <el-button
              link
              type="primary"
              class="link-btn"
              :disabled="sorting || $index === 0"
              @click="move($index, -1)"
            >
              上移
            </el-button>
            <el-button
              link
              type="primary"
              class="link-btn"
              :disabled="sorting || $index === slots.length - 1"
              @click="move($index, 1)"
            >
              下移
            </el-button>
            <el-button link type="primary" class="link-btn" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" class="link-btn" @click="onDelete(row)">删除</el-button>
          </div>
        </template>
      </el-table-column>
      </el-table>
    </div>
    <div class="panel-foot between">
      <span class="muted">共 {{ slots.length }} 个时段</span>
    </div>
  </div>

  <SlotFormDialog v-model="formState.visible" :slot="formState.slot" @saved="onSaved" />
</template>
