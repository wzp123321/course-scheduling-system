import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'

const elMessage = vi.hoisted(() => ({ info: vi.fn(), success: vi.fn(), warning: vi.fn(), error: vi.fn() }))
const elMessageBox = vi.hoisted(() => ({ confirm: vi.fn() }))
vi.mock('element-plus', () => ({ ElMessage: elMessage, ElMessageBox: elMessageBox }))

const slotApi = vi.hoisted(() => ({ listSlots: vi.fn(), deleteSlot: vi.fn(), sortSlots: vi.fn() }))
vi.mock('@/api/slot', () => slotApi)

import SlotsView from '../../SlotsView.vue'
import { useAgentContextStore } from '@/stores/agentContext'

const SlotFormDialogStub = defineComponent({
  name: 'SlotFormDialog',
  props: { modelValue: Boolean, slot: { type: Object, default: null } },
  emits: ['update:modelValue', 'saved'],
  setup() {
    return () => h('div', { class: 'slot-form-dialog-stub' })
  },
})

const mountView = async (path: string) => {
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/admin/slots', name: 'admin-slots', component: { render: () => h('div') } }],
  })
  await router.push(path)
  await router.isReady()

  const wrapper = mount(SlotsView, {
    global: {
      plugins: [pinia, router],
      directives: { loading: {} },
      stubs: {
        ElTable: true,
        ElTableColumn: true,
        ElButton: true,
        ElIcon: true,
        SlotFormDialog: SlotFormDialogStub,
      },
    },
  })
  for (let i = 0; i < 3; i += 1) {
    await flushPromises()
    await nextTick()
  }
  return { wrapper, router }
};

beforeEach(() => {
  for (const fn of Object.values(elMessage)) fn.mockClear()
  elMessageBox.confirm.mockReset()
  slotApi.listSlots.mockReset().mockResolvedValue([])
  slotApi.deleteSlot.mockReset()
  slotApi.sortSlots.mockReset()
})

describe('views/admin/SlotsView 助手引导', () => {
  it('SLOT_MANAGE 的 intent=slots 被消费并 replace 清掉，只定位不打开弹窗', async () => {
    const { wrapper, router } = await mountView('/admin/slots?intent=slots&from=assistant')

    expect(router.currentRoute.value.path).toBe('/admin/slots')
    expect(router.currentRoute.value.query).toEqual({ from: 'assistant' })
    expect(slotApi.listSlots).toHaveBeenCalledTimes(1)
    expect(useAgentContextStore().snapshot('admin')).toEqual({ routeName: 'admin-slots' })
    expect(wrapper.findComponent(SlotFormDialogStub).props('modelValue')).toBe(false)
    wrapper.unmount()
  })
})
