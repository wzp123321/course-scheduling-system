import { afterEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import type { VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import AppSwitcher from '../AppSwitcher.vue'

const ElIcon = defineComponent({ name: 'ElIcon', setup: (_, { slots }) => () => h('i', { class: 'el-icon' }, slots.default?.()) })
let wrapper: VueWrapper | null = null

const mountSwitcher = async (path: string, iconOnly = false) => {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/workbench', component: { render: () => h('div') }, meta: { area: 'workbench' } },
      { path: '/admin/analytics', component: { render: () => h('div') }, meta: { area: 'admin' } },
      { path: '/admin/students', component: { render: () => h('div') }, meta: { area: 'admin' } },
    ],
  })
  await router.push(path)
  await router.isReady()
  wrapper = mount(AppSwitcher, {
    props: { iconOnly },
    global: { plugins: [router], components: { ElIcon } },
  })
  return { wrapper, router }
};

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  sessionStorage.clear()
})

describe('components/AppSwitcher 工作区切换', () => {
  it('icon-only 仅渲染一个无文字图标按钮，带标题与可访问名称', async () => {
    const { wrapper: view } = await mountSwitcher('/workbench', true)
    const buttons = view.findAll('button')
    expect(buttons).toHaveLength(1)
    expect(buttons[0].text()).toBe('')
    expect(buttons[0].attributes('title')).toBe('切换到管理后台')
    expect(buttons[0].attributes('aria-label')).toBe('切换到管理后台')
    expect(view.find('.app-switcher').exists()).toBe(false)
  })

  it('图标切换回最近访问的管理页；没有记录时回退分析页', async () => {
    sessionStorage.setItem('css:lastAdminPath', '/admin/students')
    let mounted = await mountSwitcher('/workbench', true)
    await mounted.wrapper.find('button').trigger('click')
    await flushPromises()
    expect(mounted.router.currentRoute.value.path).toBe('/admin/students')
    mounted.wrapper.unmount()

    sessionStorage.clear()
    mounted = await mountSwitcher('/workbench', true)
    await mounted.wrapper.find('button').trigger('click')
    await flushPromises()
    expect(mounted.router.currentRoute.value.path).toBe('/admin/analytics')
  })

  it('管理端仍保留完整两段切换，不会显示工作台底部专用图标', async () => {
    const { wrapper: view } = await mountSwitcher('/admin/students', false)
    expect(view.find('.app-switcher').exists()).toBe(true)
    expect(view.find('.app-switcher-icon').exists()).toBe(false)
    expect(view.findAll('.app-switcher button')).toHaveLength(2)
  })
})
