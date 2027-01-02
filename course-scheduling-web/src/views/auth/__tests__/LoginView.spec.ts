import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { ElMessage } from 'element-plus'

const mocks = vi.hoisted(() => ({
  auth: { login: vi.fn(), register: vi.fn() },
  route: { query: {} as Record<string, unknown> },
  router: { replace: vi.fn() },
}))

vi.mock('@/stores/auth', () => ({ useAuthStore: () => mocks.auth }))
vi.mock('vue-router', () => ({
  useRoute: () => mocks.route,
  useRouter: () => mocks.router,
}))

import { ApiError } from '@/api/error'
import {
  ElButtonStub,
  ElFormItemStub,
  ElFormStub,
  ElInputStub,
} from '@/components/__tests__/epFormStubs'
import LoginView from '../LoginView.vue'

const message = {
  success: vi.spyOn(ElMessage, 'success'),
}

const mountView = () => {
  return mount(LoginView, {
    global: {
      components: {
        ElForm: ElFormStub,
        ElFormItem: ElFormItemStub,
        ElInput: ElInputStub,
        ElButton: ElButtonStub,
      },
    },
  })
};

const buttonByText = (wrapper: ReturnType<typeof mountView>, text: string) => {
  return wrapper.findAll('button').find((b) => b.text() === text)!
};

beforeEach(() => {
  vi.clearAllMocks()
  mocks.route.query = {}
  mocks.auth.login.mockResolvedValue({})
  mocks.auth.register.mockResolvedValue({})
})

describe('views/auth/LoginView', () => {
  it('默认展示登录表单，空提交被校验拦截且不调用登录接口', async () => {
    const wrapper = mountView()
    expect(wrapper.find('input[placeholder="手机号"]').exists()).toBe(true)
    expect(wrapper.find('input[placeholder="密码"]').exists()).toBe(true)
    expect(wrapper.text()).toContain('还没有账号？')

    await buttonByText(wrapper, '登录').trigger('click')
    await flushPromises()
    expect(mocks.auth.login).not.toHaveBeenCalled()
  })

  it('手机号格式非法时先被前端规则拦截', async () => {
    const wrapper = mountView()
    await wrapper.find('input[placeholder="手机号"]').setValue('12345')
    await wrapper.find('input[placeholder="密码"]').setValue('password1')
    await buttonByText(wrapper, '登录').trigger('click')
    await flushPromises()
    expect(mocks.auth.login).not.toHaveBeenCalled()
  })

  it('登录成功后按 redirect 跳转，手机号按 trim 提交', async () => {
    mocks.route.query = { redirect: '/admin/bills' }
    const wrapper = mountView()
    await wrapper.find('input[placeholder="手机号"]').setValue(' 13910000008 ')
    await wrapper.find('input[placeholder="密码"]').setValue('password1')
    await buttonByText(wrapper, '登录').trigger('click')
    await flushPromises()

    expect(mocks.auth.login).toHaveBeenCalledWith({ phone: '13910000008', password: 'password1' })
    expect(message.success).toHaveBeenCalledWith('登录成功，欢迎回来')
    expect(mocks.router.replace).toHaveBeenCalledWith('/admin/bills')
  })

  it('登录失败（40901 已注册类错误）回填字段级错误，不跳转', async () => {
    mocks.auth.login.mockRejectedValue(new ApiError(40901, '该手机号已注册'))
    const wrapper = mountView()
    await wrapper.find('input[placeholder="手机号"]').setValue('13910000008')
    await wrapper.find('input[placeholder="密码"]').setValue('password1')
    await buttonByText(wrapper, '登录').trigger('click')
    await flushPromises()

    expect(mocks.router.replace).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('该手机号已注册')
  })

  it('切换注册模式展示注册表单，注册成功提交 name/city 并跳转', async () => {
    const wrapper = mountView()
    await buttonByText(wrapper, '立即注册').trigger('click')
    await flushPromises()
    expect(mocks.router.replace).toHaveBeenCalledWith({ name: 'login', query: { mode: 'register' } })
    expect(wrapper.find('input[placeholder="姓名 / 称呼（选填）"]').exists()).toBe(true)

    await wrapper.find('input[placeholder="手机号"]').setValue('13910000009')
    await wrapper.find('input[placeholder="密码"]').setValue('newpass123')
    await wrapper.find('input[placeholder="姓名 / 称呼（选填）"]').setValue(' 李老师 ')
    await buttonByText(wrapper, '注册并进入').trigger('click')
    await flushPromises()

    expect(mocks.auth.register).toHaveBeenCalledWith({
      phone: '13910000009',
      password: 'newpass123',
      name: '李老师',
      city: undefined,
    })
    expect(message.success).toHaveBeenCalledWith('注册成功')
    expect(mocks.router.replace).toHaveBeenCalled()
  })

  it('路由带 mode=register 时直接渲染注册表单', async () => {
    mocks.route.query = { mode: 'register' }
    const wrapper = mountView()
    expect(wrapper.find('input[placeholder="姓名 / 称呼（选填）"]').exists()).toBe(true)
    expect(wrapper.text()).toContain('已有账号？')
  })
})
