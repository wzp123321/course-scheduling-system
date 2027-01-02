import type { StudentAction, StudentListItemVO } from '@/types/student'
import { yuanToCents } from '@/utils/money'

/**
 * 学生管理的纯逻辑：状态操作合法流转、「更多」菜单项、状态操作弹窗文案（frontend-design §4.3.1 / §4.3.4）。
 * 合法前置状态以契约 §5.6 为准：在读→暂停/结课/退课；暂停→恢复/退课；退课→复课；结课无状态操作。
 */

export type StudentMenuItemKey = 'price' | StudentAction | 'delete'

export interface StudentMenuItem {
  key: StudentMenuItemKey
  label: string
}

const ACTION_LABELS: Record<StudentAction, string> = {
  close: '结课',
  pause: '暂停',
  resume: '恢复',
  withdraw: '退课',
  reopen: '复课',
}

export const isStudentAction = (value: unknown): value is StudentAction => {
  return typeof value === 'string' && Object.prototype.hasOwnProperty.call(ACTION_LABELS, value)
};

/** 当前状态可用的状态操作（按菜单展示顺序） */
export const statusActions = (status: string): StudentAction[] => {
  switch (status) {
    case 'ACTIVE':
      return ['pause', 'close', 'withdraw']
    case 'PAUSED':
      return ['resume', 'withdraw']
    case 'WITHDRAWN':
      return ['reopen']
    default:
      return []
  }
};

/** 列表「更多」菜单项：修改单价（有收费标准时恒可用）+ 当前状态可用的状态操作 */
export const studentMenuItems = (row: Pick<StudentListItemVO, 'status' | 'prices'>): StudentMenuItem[] => {
  const items: StudentMenuItem[] = []
  if (Array.isArray(row.prices) && row.prices.length > 0) {
    items.push({ key: 'price', label: '修改单价' })
  }
  for (const action of statusActions(row.status)) {
    items.push({ key: action, label: ACTION_LABELS[action] })
  }
  items.push({ key: 'delete', label: '删除' })
  return items
};

export interface StudentActionConfig {
  title: string
  okText: string
  danger: boolean
  hint: (name: string) => string
  successText: (name: string) => string
}

/** 五类状态操作弹窗的标题、按钮文案、提示与成功提示（对齐原型与 frontend-design §4.3.4） */
export const STUDENT_ACTION_CONFIG: Record<StudentAction, StudentActionConfig> = {
  close: {
    title: '学生 · 结课',
    okText: '确认结课',
    danger: false,
    hint: (name) => `${name} · 名下课程同步结课，后续不再排课`,
    successText: (name) => `${name} · 结课成功`,
  },
  pause: {
    title: '学生 · 暂停',
    okText: '确认暂停',
    danger: false,
    hint: (name) => `${name} · 未上课次标记暂停待排，费用不退；恢复后作为顺延补上`,
    successText: (name) => `${name} · 暂停成功，未上课次已标记暂停待排`,
  },
  resume: {
    title: '学生 · 恢复',
    okText: '确认恢复',
    danger: false,
    hint: (name) => `${name} · 暂停期间未上的课次转入顺延待补，下月排课时补上；原收费单不重复收`,
    successText: (name) => `${name} · 恢复成功，暂停待排课次已转入顺延待补`,
  },
  withdraw: {
    title: '学生 · 退课',
    okText: '确认退课',
    danger: true,
    hint: (name) =>
      `${name} · 整退结算：已收收费单按未上节数生成退费单；未收收费单已上为 0 置已取消、已上 > 0 按已上节数重算仍为未收；未上活记录作废`,
    successText: (name) => `${name} 已退课，已完成整退结算`,
  },
  reopen: {
    title: '学生 · 复课',
    okText: '确认复课',
    danger: false,
    hint: (name) => `${name} · 按当天单价新建一轮课程，旧课程保持结课留档；已退费单不追溯`,
    successText: (name) => `${name} · 复课成功，已按当天单价新建课程`,
  },
}

/** 单价输入（元/节）合法范围（契约 §5.2、§5.5：1–9999900 分） */
export const STUDENT_PRICE_MIN_YUAN = 0.01
export const STUDENT_PRICE_MAX_YUAN = 99999
export const STUDENT_PRICE_MIN_CENTS = 1
export const STUDENT_PRICE_MAX_CENTS = 9999900

/** 校验元/节单价输入：返回错误文案，合法返回空串 */
export const priceInputError = (yuan: number | null | undefined): string => {
  if (typeof yuan !== 'number' || !Number.isFinite(yuan)) return '请填写单价'
  const cents = yuanToCents(yuan)
  if (cents < STUDENT_PRICE_MIN_CENTS || cents > STUDENT_PRICE_MAX_CENTS) return '单价范围 0.01–99999 元/节'
  return ''
};
