import MarkdownIt from 'markdown-it'

type MdToken = ReturnType<InstanceType<typeof MarkdownIt>['parse']>[number]

/**
 * 助手富文本解析：markdown-it 只产出 token，不生成 HTML 字符串。
 * 所有文本经 Vue 插值渲染，禁用原始 HTML 与外链，避免模型内容注入。
 */

export type InlineNode = {
  type: 'text' | 'strong' | 'em' | 'code'
  text: string
}

export type RichBlock =
  | { type: 'paragraph'; content: InlineNode[] }
  | { type: 'heading'; level: number; content: InlineNode[] }
  | { type: 'list'; ordered: boolean; items: InlineNode[][] }
  | { type: 'table'; headers: InlineNode[][]; rows: InlineNode[][][] }
  | { type: 'quote'; content: InlineNode[] }
  | { type: 'code'; lang: string; text: string }
  | { type: 'hr' }

export type AgentRichParsed = {
  blocks: RichBlock[]
  tail: string
}

const md = new MarkdownIt({
  html: false,
  linkify: false,
  breaks: true,
  typographer: false,
})

const parseInline = (tokens: MdToken[]): InlineNode[] => {
  const out: InlineNode[] = []
  const marks: Array<'strong' | 'em'> = []
  for (const t of tokens) {
    if (t.type === 'strong_open') marks.push('strong')
    else if (t.type === 'strong_close') marks.pop()
    else if (t.type === 'em_open') marks.push('em')
    else if (t.type === 'em_close') marks.pop()
    else if (t.type === 'code_inline') out.push({ type: 'code', text: t.content })
    else if (t.type === 'text' || t.type === 'softbreak' || t.type === 'hardbreak') {
      const text = t.type === 'text' ? t.content : '\n'
      const mark = marks[marks.length - 1]
      out.push({ type: mark ?? 'text', text })
    }
  }
  return out
};

/**
 * 流式未闭合结构保护：把最后未换行的一行（或未闭合代码块）留作纯文本尾段，
 * 已完成的块用组件渲染，避免增量到达时表格/列表反复重建闪烁。
 * 当流式结束（streaming=false）时全文按组件解析。
 */
export const splitStreamingTail = (text: string, streaming: boolean): { main: string; tail: string } => {
  if (!streaming || !text) return { main: text, tail: '' }
  const fenceCount = (text.match(/```/g) ?? []).length
  if (fenceCount % 2 === 1) {
    const idx = text.lastIndexOf('```')
    return { main: text.slice(0, idx), tail: text.slice(idx) }
  }
  if (text.endsWith('\n')) return { main: text, tail: '' }
  const lines = text.split('\n')
  const lastLine = lines.pop() ?? ''
  return { main: lines.join('\n'), tail: lastLine }
};

export const parseAgentRichText = (text: string, streaming = false): AgentRichParsed => {
  const { main, tail } = splitStreamingTail(text, streaming)
  if (!main.trim()) return { blocks: [], tail }
  const tokens = md.parse(main, {})
  const blocks: RichBlock[] = []

  for (let i = 0; i < tokens.length; i++) {
    const t = tokens[i]
    if (t.type === 'paragraph_open') {
      const inline = tokens[i + 1]
      blocks.push({ type: 'paragraph', content: inline?.type === 'inline' ? parseInline(inline.children ?? []) : [] })
      i += 2
    } else if (t.type === 'heading_open') {
      const inline = tokens[i + 1]
      blocks.push({
        type: 'heading',
        level: Number(t.tag.slice(1)) || 4,
        content: inline?.type === 'inline' ? parseInline(inline.children ?? []) : [],
      })
      i += 2
    } else if (t.type === 'blockquote_open') {
      const inlines: InlineNode[] = []
      let depth = 1
      i++
      while (i < tokens.length && depth > 0) {
        const cur = tokens[i]
        if (cur.type === 'blockquote_open') depth++
        else if (cur.type === 'blockquote_close') depth--
        else if (cur.type === 'inline') inlines.push(...parseInline(cur.children ?? []))
        i++
      }
      i--
      blocks.push({ type: 'quote', content: inlines })
    } else if (t.type === 'bullet_list_open' || t.type === 'ordered_list_open') {
      const ordered = t.type === 'ordered_list_open'
      const items: InlineNode[][] = []
      let depth = 1
      i++
      while (i < tokens.length && depth > 0) {
        const cur = tokens[i]
        if (cur.type === 'bullet_list_open' || cur.type === 'ordered_list_open') depth++
        else if (cur.type === 'bullet_list_close' || cur.type === 'ordered_list_close') depth--
        else if (depth === 1 && cur.type === 'inline') items.push(parseInline(cur.children ?? []))
        i++
      }
      i--
      blocks.push({ type: 'list', ordered, items })
    } else if (t.type === 'table_open') {
      const headers: InlineNode[][][] = []
      const rows: InlineNode[][][] = []
      let inHead = false
      let inBody = false
      let currentRow: InlineNode[][] | null = null
      let depth = 1
      i++
      while (i < tokens.length && depth > 0) {
        const cur = tokens[i]
        if (cur.type === 'table_open') depth++
        else if (cur.type === 'table_close') depth--
        else if (depth === 1 && cur.type === 'thead_open') inHead = true
        else if (depth === 1 && cur.type === 'thead_close') inHead = false
        else if (depth === 1 && cur.type === 'tbody_open') inBody = true
        else if (depth === 1 && cur.type === 'tbody_close') inBody = false
        else if (depth === 1 && cur.type === 'tr_open') currentRow = []
        else if (depth === 1 && cur.type === 'tr_close' && currentRow) {
          if (inHead) headers.push(currentRow)
          else if (inBody && currentRow.length > 0) rows.push(currentRow)
          currentRow = null
        } else if (depth === 1 && cur.type === 'inline' && currentRow) {
          currentRow.push(parseInline(cur.children ?? []))
        }
        i++
      }
      i--
      // 只有表头无数据行时不渲染空表，流式期间整块交给 tail
      if (headers[0]?.length && rows.length > 0) {
        blocks.push({ type: 'table', headers: headers[0], rows })
      } else if (streaming) {
        const tableStart = main.lastIndexOf('\n|')
        const tailStart = tableStart >= 0 ? tableStart + 1 : 0
        return { blocks, tail: main.slice(tailStart) + (tail ? `\n${tail}` : '') }
      }
    } else if (t.type === 'fence' || t.type === 'code_block') {
      blocks.push({ type: 'code', lang: t.info?.trim() || '', text: t.content })
    } else if (t.type === 'hr') {
      blocks.push({ type: 'hr' })
    }
  }
  return { blocks, tail }
};

export const inlineText = (nodes: InlineNode[]): string => {
  return nodes.map((n) => n.text).join('')
};

export const plainInline = (text: string): InlineNode[] => {
  return [{ type: 'text', text }]
};
