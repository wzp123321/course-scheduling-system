import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import AgentRichContent from '../AgentRichContent.vue'
import { ElTableColumnStub, ElTableStub } from './epTableStubs'

const render = (content: string, streaming = false) => {
  return mount(AgentRichContent, {
    props: { content, streaming },
    global: {
      plugins: [ElementPlus],
      components: {
        'el-table': ElTableStub,
        'el-table-column': ElTableColumnStub,
      },
    },
  })
};

describe('AgentRichContent 组件化渲染', () => {
  it('表格渲染为 el-table 且无裸 Markdown 竖线', () => {
    const w = render('| 学生 | 课次 |\n| --- | --- |\n| 张伟 | 4 |\n| 李雷 | 2 |')
    expect(w.find('.el-table').exists()).toBe(true)
    const rows = w.findAll('.el-table__row').map((r) => r.text()).join(' ')
    expect(rows).toContain('张伟')
    expect(rows).toContain('李雷')
    expect(w.text()).not.toContain('| --- |')
    w.unmount()
  })

  it('列表、加粗、引用、行内代码与代码块分别用组件/样式渲染', () => {
    const w = render('**合计** 4 节\n\n- 张伟 `90分钟`\n- 李雷 60分钟\n\n> 请先核对\n\n```json\n{"a":1}\n```')
    expect(w.find('.agent-rich-strong').text()).toBe('合计')
    expect(w.find('.agent-rich-inline-code').text()).toBe('90分钟')
    expect(w.findAll('.agent-rich-item')).toHaveLength(2)
    expect(w.find('.el-alert').text()).toContain('请先核对')
    expect(w.find('.agent-rich-pre').text()).toContain('{"a":1}')
    expect(w.text()).not.toContain('**')
    w.unmount()
  })

  it('模型原始 HTML 与 javascript: 链接不产生可执行节点', () => {
    const w = render('<script>alert(1)</script> 与 [点我](javascript:alert(1)) 与 <img src=x onerror=alert(1)>')
    expect(w.find('script').exists()).toBe(false)
    expect(w.find('img').exists()).toBe(false)
    expect(w.find('a').exists()).toBe(false)
    expect(w.text()).toContain('alert(1)')
    w.unmount()
  })

  it('流式未闭合表格不渲染空表，补全后切换为表格组件', () => {
    const partial = '| 学生 | 课次 |\n| --- | --- |\n| 张伟 |'
    const a = render(partial, true)
    expect(a.find('.el-table').exists()).toBe(false)
    expect(a.find('.agent-rich-tail').text()).toContain('张伟')
    a.unmount()

    const b = render(`${partial} 4 |\n`, false)
    expect(b.find('.el-table').exists()).toBe(true)
    expect(b.findAll('.el-table__row').map((r) => r.text()).join(' ')).toContain('张伟')
    b.unmount()
  })

  it('流式未闭合代码块作为尾段纯文本，不产生半截代码组件', () => {
    const w = render('说明\n```json\n{"a":', true)
    expect(w.find('.agent-rich-pre').exists()).toBe(false)
    expect(w.find('.agent-rich-tail').text()).toContain('```json')
    w.unmount()
  })
})
