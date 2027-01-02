import { defineComponent, h, type VNode } from 'vue'

/**
 * jsdom 下真实 el-table 因布局宽度为 0 不渲染数据行，
 * 测试用轻量替身读取列 VNode 的 label / prop / scoped slot，验证表格数据本身。
 */
type ColumnVNode = VNode & {
  props?: { label?: string; prop?: string }
  children?: { default?: (scope: { row: unknown }) => VNode[] | string | number } | null
}

const flattenColumns = (nodes: VNode[]): ColumnVNode[] => {
  const out: ColumnVNode[] = []
  for (const n of nodes) {
    if (typeof n.type === 'symbol' && Array.isArray(n.children)) {
      out.push(...flattenColumns(n.children as VNode[]))
    } else {
      out.push(n as ColumnVNode)
    }
  }
  return out
};

export const ElTableStub = defineComponent({
  name: 'ElTable',
  props: { data: { type: Array, default: () => [] } },
  setup(props, { slots, attrs }) {
    return () => {
      const cols = flattenColumns(slots.default?.() ?? [])
      const rows = props.data as unknown[]
      return h('div', { class: ['el-table', attrs.class] }, [
        h('div', { class: 'el-table__header' }, cols.map((c) => h('span', { class: 'el-table__cell' }, c.props?.label ?? ''))),
        h(
          'div',
          { class: 'el-table__body' },
          rows.map((row) =>
            h(
              'div',
              { class: 'el-table__row' },
              cols.map((c) => {
                const renderCell = (c.children as { default?: (scope: { row: unknown }) => VNode[] | string | number } | null)?.default
                const raw = renderCell ? renderCell({ row }) : (row as Record<string, unknown>)[c.props?.prop ?? '']
                return h('span', { class: 'el-table__cell' }, raw as VNode[] | string | number)
              }),
            ),
          ),
        ),
      ])
    }
  },
})

export const ElTableColumnStub = defineComponent({
  name: 'ElTableColumn',
  props: { label: String, prop: String },
  setup() {
    return () => null
  },
})
