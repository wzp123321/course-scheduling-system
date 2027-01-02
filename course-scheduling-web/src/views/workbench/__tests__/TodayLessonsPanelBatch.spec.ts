import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import TodayLessonsPanel from '../components/TodayLessonsPanel.vue'
import type { WorkbenchLessonVO } from '@/types/workbench'

const lesson = (id: number, operable = true): WorkbenchLessonVO => {
  return {
    lessonId: id, studentId: id, studentName: `学生${id}`, subjectId: 1, subjectName: '语文',
    lessonDate: '2026-12-29', slotName: '上午', slotStart: '09:00', slotEnd: '11:00',
    plannedMinutes: 120, actualMinutes: null, shortMinutes: 0,
    status: operable ? 'PENDING' : 'COMPLETED', statusLabel: operable ? '待上课' : '已完成',
    pausedPending: false, isMakeup: false, billId: 1, operable,
  }
};

describe('views/workbench/TodayLessonsPanel 批量办理', () => {
  it('仅可办理课次可勾选，选择后发出批量完成与批量请假事件', async () => {
    const wrapper = mount(TodayLessonsPanel, {
      props: { lessons: [lesson(1), lesson(2), lesson(3, false)], date: '2026-12-29', loading: false },
      global: { plugins: [ElementPlus] },
    })

    expect(wrapper.findAll('.tl-batch input[type="checkbox"]').length).toBe(1)
    const rowCheckboxes = wrapper.findAll('.tl-status input[type="checkbox"]')
    expect(rowCheckboxes).toHaveLength(2)

    await rowCheckboxes[0].setValue(true)
    expect(wrapper.find('.tl-batch-count').text()).toContain('已选 1 / 2 节')

    await wrapper.findAll('button').find((b) => b.text() === '批量完成')!.trigger('click')
    await wrapper.findAll('button').find((b) => b.text() === '批量请假')!.trigger('click')
    expect(wrapper.emitted('batch-complete')).toEqual([[[1]]])
    expect(wrapper.emitted('batch-leave')).toEqual([[[1]]])

    await wrapper.findAll('.tl-batch input[type="checkbox"]')[0].setValue(true)
    expect(wrapper.find('.tl-batch-count').text()).toContain('已选 2 / 2 节')
  })
})
