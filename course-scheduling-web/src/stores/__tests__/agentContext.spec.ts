import { beforeEach, describe, expect, it } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useAgentContextStore } from '@/stores/agentContext'

describe('agentContext 页面上下文 store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    window.localStorage.clear()
    window.sessionStorage.clear()
  })

  it('setPageContext 只接受白名单键，snapshot 按区域过滤 routeName', () => {
    const ctx = useAgentContextStore()
    ctx.setPageContext('admin-lessons', {
      routeName: 'admin-lessons',
      month: '2027-02',
      studentId: 18,
      token: 'x',
      keyword: '张',
    } as never)
    expect(ctx.context).toEqual({ routeName: 'admin-lessons', month: '2027-02', studentId: 18 })
    expect(ctx.snapshot('admin')).toEqual({ routeName: 'admin-lessons', month: '2027-02', studentId: 18 })
    expect(ctx.snapshot('workbench')).toBeNull()
    expect(window.localStorage.length).toBe(0)
    expect(window.sessionStorage.length).toBe(0)
  })

  it('旧页面卸载的 clearPageContext 不会清掉新页面刚登记的上下文', () => {
    const ctx = useAgentContextStore()
    ctx.setPageContext('admin-students', { routeName: 'admin-students', studentId: 18 })
    ctx.setPageContext('admin-bills', { routeName: 'admin-bills', month: '2027-02' })
    ctx.clearPageContext('admin-students')
    expect(ctx.context).toEqual({ routeName: 'admin-bills', month: '2027-02' })
    ctx.clearPageContext('admin-bills')
    expect(ctx.context).toEqual({})
  })

  it('用户点掉的键被过滤；页面再次登记（同 owner 的完整快照）不会让已移除键回来', () => {
    const ctx = useAgentContextStore()
    ctx.setPageContext('owner-a', { routeName: 'admin-bills', month: '2027-02', studentId: 5 })
    ctx.dismissKey('studentId')
    expect(ctx.snapshot('admin')).toEqual({ routeName: 'admin-bills', month: '2027-02' })
    ctx.setPageContext('owner-a', { routeName: 'admin-bills', month: '2027-03', studentId: 5 })
    expect(ctx.snapshot('admin')).toEqual({ routeName: 'admin-bills', month: '2027-03' })
  })

  it('换 owner 时移除记录重置；dismissAll 清空当前所有键但保留 owner', () => {
    const ctx = useAgentContextStore()
    ctx.setPageContext('owner-a', { routeName: 'admin-bills', month: '2027-02', studentId: 5 })
    ctx.dismissKey('studentId')
    ctx.setPageContext('owner-b', { routeName: 'admin-bills', month: '2027-02', studentId: 5 })
    expect(ctx.snapshot('admin')).toEqual({ routeName: 'admin-bills', month: '2027-02', studentId: 5 })
    ctx.dismissAll()
    expect(ctx.snapshot('admin')).toBeNull()
    expect(ctx.owner).toBe('owner-b')
    ctx.clearAll()
    expect(ctx.context).toEqual({})
    expect(ctx.owner).toBeNull()
  })

  it('routeName 与区域不符时（如 admin 页面登记了工作台路由）被过滤为 null', () => {
    const ctx = useAgentContextStore()
    ctx.setPageContext('x', { routeName: 'workbench-home' })
    expect(ctx.snapshot('admin')).toBeNull()
    expect(ctx.snapshot('workbench')).toEqual({ routeName: 'workbench-home' })
  })
})
