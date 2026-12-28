<script setup lang="ts">
import { computed } from 'vue'
import type { InlineNode, RichBlock } from '@/utils/agentMarkdown'
import { inlineText, parseAgentRichText, plainInline } from '@/utils/agentMarkdown'
import AgentInlineText from './AgentInlineText.vue'

/**
 * 助手正文富文本渲染：markdown-it token -> Element Plus 组件树。
 * 不生成也不注入 HTML 字符串；流式期间把未完成的末行留在纯文本尾段避免闪烁。
 */
const props = defineProps<{ content: string; streaming?: boolean; caret?: boolean }>()
const parsed = computed(() => parseAgentRichText(props.content, props.streaming === true))
const tailNodes = computed<InlineNode[]>(() => plainInline(parsed.value.tail))

type TableBlock = Extract<RichBlock, { type: 'table' }>

function headerText(nodes: InlineNode[]): string {
  return inlineText(nodes)
}

function tableRows(block: TableBlock): InlineNode[][][] {
  return block.rows
}

function cellText(row: unknown, index: number): string {
  return inlineText(Array.isArray(row) ? (row[index] as InlineNode[] | undefined) ?? [] : [])
}
</script>

<template>
  <div class="agent-rich" data-agent-rich>
    <template v-for="(block, index) in parsed.blocks" :key="index">
      <el-table
        v-if="block.type === 'table'"
        class="agent-rich-table"
        :data="tableRows(block)"
        border
        stripe
        size="small"
      >
        <el-table-column
          v-for="(header, ci) in block.headers"
          :key="ci"
          :label="headerText(header)"
          min-width="72"
        >
          <template #default="{ row }">
            <span class="agent-rich-cell">{{ cellText(row, ci) }}</span>
          </template>
        </el-table-column>
      </el-table>

      <el-alert
        v-else-if="block.type === 'quote'"
        class="agent-rich-alert"
        type="info"
        :title="headerText(block.content)"
        :closable="false"
        show-icon
      />

      <div v-else-if="block.type === 'list'" :class="block.ordered ? 'agent-rich-ol' : 'agent-rich-ul'">
        <div v-for="(item, li) in block.items" :key="li" class="agent-rich-item">
          <span class="agent-rich-marker">{{ block.ordered ? `${li + 1}.` : '•' }}</span>
          <span class="agent-rich-item-text"><AgentInlineText :nodes="item" /></span>
        </div>
      </div>

      <pre v-else-if="block.type === 'code'" class="agent-rich-pre"><code>{{ block.text }}</code></pre>

      <h4 v-else-if="block.type === 'heading'" class="agent-rich-heading">
        <AgentInlineText :nodes="block.content" />
      </h4>

      <el-divider v-else-if="block.type === 'hr'" class="agent-rich-hr" />

      <p v-else class="agent-rich-p"><AgentInlineText :nodes="block.content" /></p>
    </template>

    <p v-if="parsed.tail" class="agent-rich-tail">
      <AgentInlineText :nodes="tailNodes" />
      <span v-if="caret" class="agent-rich-caret" />
    </p>
    <span v-else-if="caret" class="agent-rich-caret" />
  </div>
</template>

<style scoped>
.agent-rich {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
  min-width: 0;
  font-size: 13px;
  line-height: 1.65;
  color: var(--el-text-color-primary);
  word-break: break-word;
}
.agent-rich-p,
.agent-rich-tail,
.agent-rich-heading,
.agent-rich-item-text {
  margin: 0;
  white-space: pre-wrap;
}
.agent-rich-heading {
  font-size: 13.5px;
  font-weight: 600;
}
.agent-rich-tail {
  color: var(--el-text-color-regular);
}
.agent-rich-table {
  width: 100%;
  font-size: 12px;
}
.agent-rich-cell {
  white-space: pre-wrap;
  word-break: break-word;
}
.agent-rich-alert {
  padding: 6px 10px;
}
.agent-rich-ul,
.agent-rich-ol {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.agent-rich-item {
  display: flex;
  gap: 6px;
  align-items: flex-start;
}
.agent-rich-marker {
  flex: none;
  color: var(--el-text-color-secondary);
}
.agent-rich-item-text {
  min-width: 0;
}
.agent-rich-pre {
  margin: 0;
  padding: 8px 10px;
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  font-size: 12px;
  overflow-x: auto;
  white-space: pre;
}
.agent-rich-inline-code {
  padding: 0 4px;
  border-radius: 3px;
  background: var(--el-fill-color);
  color: var(--el-color-primary);
  font-size: 0.92em;
  white-space: break-spaces;
}
.agent-rich-strong {
  font-weight: 600;
}
.agent-rich-hr {
  margin: 2px 0;
}
.agent-rich-caret {
  display: inline-block;
  width: 2px;
  height: 1em;
  margin-left: 2px;
  vertical-align: -2px;
  background: var(--el-color-primary);
  animation: agent-rich-caret-blink 1s steps(1) infinite;
}
@keyframes agent-rich-caret-blink {
  50% { opacity: 0; }
}
</style>
