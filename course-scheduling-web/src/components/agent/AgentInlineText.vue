<script setup lang="ts">
import type { InlineNode } from '@/utils/agentMarkdown'

defineProps<{ nodes: InlineNode[] }>()
</script>

<template>
  <template v-for="(node, index) in nodes" :key="index">
    <code v-if="node.type === 'code'" class="agent-rich-inline-code">{{ node.text }}</code>
    <strong v-else-if="node.type === 'strong'" class="agent-rich-strong">{{ node.text }}</strong>
    <em v-else-if="node.type === 'em'">{{ node.text }}</em>
    <span v-else>{{ node.text }}</span>
  </template>
</template>
