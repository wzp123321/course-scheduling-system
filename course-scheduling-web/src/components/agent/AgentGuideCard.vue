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
</script>

<template>
  <div class="agent-guide-card" :data-action-id="action.id">
    <div class="agent-card-head">
      <div class="agent-card-title">{{ preview?.title || action.kindLabel }}</div>
      <span class="agent-card-status">仅引导</span>
    </div>
    <div class="agent-card-meta">{{ action.kindLabel }}<span v-if="preview"> · 目标：{{ preview.targetLabel }}</span></div>
    <div v-if="preview" class="agent-guide-summary">{{ preview.summary }}</div>
    <ul v-if="preview && preview.impacts.length > 0" class="agent-guide-impacts">
      <li v-for="(impact, index) in preview.impacts" :key="`${impact.type}-${index}`">
        <span class="agent-guide-label">{{ impact.label }}：</span>{{ impact.description }}
        <span v-if="impact.amountCents !== null"> · {{ formatYuan(impact.amountCents) }}</span>
        <span v-if="impact.count !== null"> · {{ impact.count }} 项</span>
        <span v-if="impact.month"> · {{ impact.month }}</span>
      </li>
    </ul>
    <ul v-if="preview && preview.warnings.length > 0" class="agent-guide-warnings">
      <li v-for="(warning, index) in preview.warnings" :key="index">{{ warning }}</li>
    </ul>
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
    <p v-if="linkError" class="agent-guide-error">{{ linkError }}</p>
    <p class="agent-guide-hint">引导只打开原业务页面，请在该页面核对后自行提交；助手不会代为办理。</p>
  </div>
</template>

<style scoped>
.agent-guide-card {
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
  padding: 10px 12px;
  background: var(--el-bg-color);
  margin-bottom: 10px;
  font-size: 12.5px;
  line-height: 1.7;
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
.agent-card-status {
  flex: none;
  padding: 0 8px;
  border-radius: var(--el-border-radius-base);
  font-size: 11.5px;
  background: var(--el-fill-color);
  color: var(--el-text-color-regular);
}
.agent-card-meta {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.agent-guide-summary {
  margin-top: 4px;
  color: var(--el-text-color-primary);
}
.agent-guide-impacts,
.agent-guide-warnings {
  margin: 4px 0 0;
  padding-left: 18px;
}
.agent-guide-warnings {
  color: var(--el-color-warning);
}
.agent-guide-label {
  color: var(--el-text-color-secondary);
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
.agent-guide-error {
  margin: 6px 0 0;
  color: var(--el-color-danger);
}
.agent-guide-hint {
  margin: 6px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 11.5px;
}
</style>
