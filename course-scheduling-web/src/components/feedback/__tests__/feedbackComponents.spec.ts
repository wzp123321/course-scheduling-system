import { describe, expect, it } from 'vitest'
import FeedbackDialog from '../FeedbackDialog.vue'
import FeedbackInboxView from '@/views/admin/feedback/FeedbackInboxView.vue'

describe('使用反馈前端组件', () => {
  it('提交弹窗与开发者收件箱可正常加载', () => {
    expect(FeedbackDialog).toBeTruthy()
    expect(FeedbackInboxView).toBeTruthy()
  })
})
