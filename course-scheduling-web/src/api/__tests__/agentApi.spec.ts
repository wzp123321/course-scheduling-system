import { beforeEach, describe, expect, it, vi } from 'vitest'

const request = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  put: vi.fn(),
  delete: vi.fn(),
  upload: vi.fn(),
}))
const handleUnauthorizedResponse = vi.hoisted(() => vi.fn())
vi.mock('@/api/request', () => ({ request, handleUnauthorizedResponse }))

import {
  cancelAgentAction,
  cancelAgentRun,
  confirmAgentAction,
  createAgentRun,
  getAgentAction,
  getAgentConversation,
  getAgentRun,
  getAgentStatus,
  listAgentConversations,
} from '../agent'
import type { AgentRunCreateRequest } from '@/types/agent'

const silent = { meta: { silentError: true } }

beforeEach(() => {
  for (const fn of Object.values(request)) fn.mockReset()
  for (const fn of Object.values(request)) fn.mockResolvedValue(undefined)
})

describe('api/agent 普通接口契约', () => {
  it('状态、会话列表与详情：URL/query/默认分页/静默错误', () => {
    getAgentStatus('workbench')
    expect(request.get).toHaveBeenNthCalledWith(1, '/agent/status', {
      params: { area: 'workbench' },
      ...silent,
    })

    listAgentConversations({ area: 'admin', page: 2, size: 50 })
    expect(request.get).toHaveBeenNthCalledWith(2, '/agent/conversations', {
      params: { area: 'admin', page: 2, size: 50 },
      ...silent,
    })

    getAgentConversation(9)
    expect(request.get).toHaveBeenNthCalledWith(3, '/agent/conversations/9', {
      params: { messagePage: 1, messageSize: 30, actionPage: 1, actionSize: 20 },
      ...silent,
    })

    getAgentConversation(9, { messagePage: 3, messageSize: 10, actionPage: 2, actionSize: 5 })
    expect(request.get).toHaveBeenNthCalledWith(4, '/agent/conversations/9', {
      params: { messagePage: 3, messageSize: 10, actionPage: 2, actionSize: 5 },
      ...silent,
    })
  })

  it('创建 run 只发送 5 个契约字段，缺省 conversationId/context 归一为 null', () => {
    const input = {
      conversationId: 5,
      area: 'admin',
      message: '帮我看看今天课表',
      context: { routeName: 'admin-lessons', lessonId: 9 },
      clientRequestId: 'req-1',
      token: 'must-not-leak',
      filters: { keyword: '张' },
    } as unknown as AgentRunCreateRequest
    createAgentRun(input)
    expect(request.post).toHaveBeenNthCalledWith(
      1,
      '/agent/runs',
      {
        conversationId: 5,
        area: 'admin',
        message: '帮我看看今天课表',
        context: { routeName: 'admin-lessons', lessonId: 9 },
        clientRequestId: 'req-1',
      },
      silent,
    )
    expect(Object.keys(request.post.mock.calls[0][1] as object).sort()).toEqual([
      'area',
      'clientRequestId',
      'context',
      'conversationId',
      'message',
    ])

    createAgentRun({
      conversationId: undefined as unknown as null,
      area: 'workbench',
      message: '新会话',
      context: undefined as unknown as null,
      clientRequestId: 'req-2',
    })
    expect(request.post).toHaveBeenNthCalledWith(
      2,
      '/agent/runs',
      {
        conversationId: null,
        area: 'workbench',
        message: '新会话',
        context: null,
        clientRequestId: 'req-2',
      },
      silent,
    )
  })

  it('run 取消/查询与动作查询/取消的 URL 和空请求体', () => {
    cancelAgentRun(77)
    expect(request.post).toHaveBeenNthCalledWith(1, '/agent/runs/77/cancel', undefined, silent)

    getAgentRun(77)
    expect(request.get).toHaveBeenNthCalledWith(1, '/agent/runs/77', silent)

    getAgentAction(11)
    expect(request.get).toHaveBeenNthCalledWith(2, '/agent/actions/11', silent)

    cancelAgentAction(11)
    expect(request.post).toHaveBeenNthCalledWith(2, '/agent/actions/11/cancel', undefined, silent)
  })

  it('确认动作只提交 expectedRevision，不携带任何业务参数', () => {
    confirmAgentAction(11, 'rev-2')
    expect(request.post).toHaveBeenNthCalledWith(1, '/agent/actions/11/confirm', { expectedRevision: 'rev-2' }, silent)
    expect(request.post.mock.calls[0][1]).toEqual({ expectedRevision: 'rev-2' })
    expect(Object.keys(request.post.mock.calls[0][1] as object)).toEqual(['expectedRevision'])
  })
})
