import { describe, expect, it } from 'vitest'
import StudentBatchGradeDialog from '../StudentBatchGradeDialog.vue'
import StudentBatchStatusDialog from '../StudentBatchStatusDialog.vue'
import StudentsView from '../../StudentsView.vue'

describe('学生批量操作组件', () => {
  it('批量弹窗与学生列表可正常加载', () => {
    expect(StudentBatchGradeDialog).toBeTruthy()
    expect(StudentBatchStatusDialog).toBeTruthy()
    expect(StudentsView).toBeTruthy()
  })
})
