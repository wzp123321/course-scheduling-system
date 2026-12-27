<script setup lang="ts">
import { computed, ref } from 'vue'
import type { AgentActionVO, AgentGuideLinkVO } from '@/types/agent'
import { validatedGuideLink } from '@/utils/agent'
import { formatYuan } from '@/utils/money'

/**
 * 引导卡（design-detail §10.5.3）：只展示服务端引导，不提供确认/取消/写调用。
 * 链接先经白名单校验；批量引导逐条链接，不提供“一键全办”。
 */
const props = defineProps<{ action: AgentActionVO }>()
const emit = defineEmits<{ (e: 'open-guide', link: AgentGuideLinkVO): void }>()

const preview = computed(() => props.action.preview)
const guide = computed(() => preview.value?.guide ?? null)
const linkError = ref('')

function onOpen(link: AgentGuideLinkVO): void {
  const target = validatedGuideLink(link)
  if (!target) {
    linkError.value = '引导链接无效或与目标区域不一致，未导航；请返回原页面办理。'
    return
  }
  linkError.value = ''
  emit('open-guide', link)
}

function impactDetail(impact: {
  description: string
  amountCents: number | null
  count: number | null
  month: string | null
}): string {
  const parts = [impact.description]
  if (impact.amountCents !== null) parts.push(formatYuan(impact.amountCents))
  if (impact.count !== null) parts.push(`${impact.count} 项`)
  if (impact.month) parts.push(impact.month)
  return parts.join(' · ')
}
</script>

<template>
  <el-card class="agent-guide-card" shadow="never" :data-action-id="action.id">
    <template #header>
      <div class="agent-card-head">
        <span class="agent-card-title">{{ preview?.title || action.kindLabel }}</span>
        <el-tag size="small" type="info" effect="plain">仅引导</el-tag>
      </div>
    </template>

    <div class="agent-card-body">
      <div class="agent-card-meta">
        <el-tag size="small" type="info" effect="plain">{{ action.kindLabel }}</el-tag>
        <el-tag v-if="preview" size="small" type="info" effect="plain">目标：{{ preview.targetLabel }}</el-tag>
      </div>
      <div v-if="preview" class="agent-guide-summary">{{ preview.summary }}</div>

      <el-descriptions
        v-if="preview && preview.impacts.length > 0"
        class="agent-ep-desc"
        :column="1"
        border
        size="small"
      >
        <el-descriptions-item v-for="(impact, index) in preview.impacts" :key="`${impact.type}-${index}`" :label="impact.label">
          {{ impactDetail(impact) }}
        </el-descriptions-item>
      </el-descriptions>

      <el-alert
        v-if="preview && preview.warnings.length > 0"
        class="agent-guide-warnings"
        type="warning"
        :closable="false"
        show-icon
      >
        <template #title>
          <ul class="agent-alert-list">
            <li v-for="(warning, index) in preview.warnings" :key="index">{{ warning }}</li>
          </ul>
        </template>
      </el-alert>

      <p v-if="guide?.summary" class="agent-guide-text">{{ guide.summary }}</p>
      <div v-if="guide && guide.links.length > 0" class="agent-guide-links">
        <el-button
          v-for="(link, index) in guide.links"
          :key="`${link.intent}-${link.objectType ?? ''}-${link.objectId ?? index}-${index}`"
          class="agent-guide-link-btn"
          size="small"
          type="primary"
          plain
          @click="onOpen(link)"
        >
          {{ link.label || '去处理' }}
        </el-button>
      </div>
      <el-alert
        v-if="linkError"
        class="agent-guide-error"
        type="error"
        :closable="false"
        :title="linkError"
      />
      <p class="agent-guide-hint">引导只打开原业务页面，请在该页面核对后自行提交；助手不会代为办理。</p>
    </div>
  </el-card>
</template>

<style scoped>
.agent-guide-card {
  margin-bottom: 10px;
  font-size: 12.5px;
  line-height: 1.7;
}
.agent-guide-card :deep(.el-card__header) {
  padding: 8px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.agent-guide-card :deep(.el-card__body) {
  padding: 10px 12px;
}
.agent-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.agent-card-title {
  font-weight: 600;
  font-size: 13.5px;
  color: var(--el-text-color-primary);
}
.agent-card-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.agent-guide-summary {
  margin-top: 6px;
  color: var(--el-text-color-primary);
}
.agent-ep-desc {
  width: 100%;
  margin-top: 6px;
}
.agent-guide-warnings,
.agent-guide-error {
  margin-top: 8px;
}
.agent-alert-list {
  margin: 2px 0 0;
  padding-left: 16px;
}
.agent-guide-text {
  margin: 6px 0 0;
  white-space: pre-wrap;
}
.agent-guide-links {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}
.agent-guide-hint {
  margin: 8px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 11.5px;
}
</style>
