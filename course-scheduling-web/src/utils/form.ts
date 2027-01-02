import type { FormItemRule } from 'element-plus'
import type { Ref } from 'vue'
import { toFieldErrorMap } from '@/api/error'
import {
  PASSWORD_MAX_LENGTH,
  PASSWORD_MIN_LENGTH,
  exceedsMaxLength,
  isOptionalPhone,
  isPassword,
  isPhone,
} from './validators'

const TRIGGER: string[] = ['blur', 'change']

const textOf = (value: unknown): string => {
  return typeof value === 'string' ? value : value === null || value === undefined ? '' : String(value)
};

/** 必填规则（空串 / 纯空白均视为未填） */
export const required = (message = '此项为必填项'): FormItemRule => {
  return {
    required: true,
    message,
    trigger: TRIGGER,
    validator: (_rule, value, callback) => {
      if (value === null || value === undefined || textOf(value).trim() === '') {
        callback(new Error(message))
        return
      }
      callback()
    },
  }
};

/** 手机号格式：空值放行（与 required 搭配使用），非空须为 1 开头的 11 位数字 */
export const phoneRule: FormItemRule = {
  trigger: TRIGGER,
  validator: (_rule, value, callback) => {
    const v = textOf(value).trim()
    if (v === '' || isPhone(v)) {
      callback()
      return
    }
    callback(new Error('请输入 11 位手机号'))
  },
}

/** 选填手机号：空串放行，非空须为 11 位手机号 */
export const optionalPhoneRule: FormItemRule = {
  trigger: TRIGGER,
  validator: (_rule, value, callback) => {
    const v = textOf(value).trim()
    if (isOptionalPhone(v)) {
      callback()
      return
    }
    callback(new Error('请输入 11 位手机号'))
  },
}

/** 密码长度 8–20 位（不 trim）；空值放行，与 required 搭配使用 */
export const passwordRule: FormItemRule = {
  trigger: TRIGGER,
  validator: (_rule, value, callback) => {
    const v = textOf(value)
    if (v === '' || isPassword(v)) {
      callback()
      return
    }
    callback(new Error(`密码长度为 ${PASSWORD_MIN_LENGTH}–${PASSWORD_MAX_LENGTH} 位`))
  },
}

/** 最大长度规则：空值放行，超过 max 报错 */
export const maxLenRule = (max: number): FormItemRule => {
  return {
    trigger: TRIGGER,
    validator: (_rule, value, callback) => {
      const v = textOf(value)
      if (v === '' || !exceedsMaxLength(v, max)) {
        callback()
        return
      }
      callback(new Error(`最多输入 ${max} 个字符`))
    },
  }
};

/** 手机号脱敏：13800138000 → 138****8000 */
export const maskPhone = (phone: string | null | undefined): string => {
  if (!phone) return ''
  const digits = phone.trim()
  if (digits.length < 7) return digits
  return `${digits.slice(0, 3)}****${digits.slice(-4)}`
};

/**
 * 服务器字段错误（40001 → data.fieldErrors）回填到表单的 serverErrors。
 * 命中时返回 true；其他错误返回 false（由请求层统一提示）。
 */
export const applyServerErrors = (target: Ref<Record<string, string>>, err: unknown): boolean => {
  const map = toFieldErrorMap(err)
  if (!map) return false
  const next: Record<string, string> = { ...target.value }
  for (const [field, message] of Object.entries(map)) {
    if (!(field in next)) next[field] = message
  }
  target.value = next
  return true
};

/** 字段输入时清除对应的服务器错误 */
export const clearServerError = (target: Ref<Record<string, string>>, field: string): void => {
  if (!(field in target.value)) return
  const next: Record<string, string> = { ...target.value }
  delete next[field]
  target.value = next
};

/* ------------------------------ 时段模板校验（契约 §6.2 / §6.3） ------------------------------ */

/** 时段名称长度上限（契约 §6.2：1–10 字符） */
export const SLOT_NAME_MAX_LENGTH = 10

/** 'HH:mm'（24 小时制，00:00–23:59） */
const HHMM_PATTERN = /^([01]\d|2[0-3]):[0-5]\d$/

/** 是否为合法 'HH:mm' 时刻 */
export const isHHmm = (value: string): boolean => {
  return HHMM_PATTERN.test(value)
};

/**
 * 时段名称：必填 + 1–10 字符（契约 §6.2；trim 后判空与计数，设计拟稿：blur / change 触发）。
 */
export const slotNameRule: FormItemRule = {
  trigger: TRIGGER,
  validator: (_rule, value, callback) => {
    const v = textOf(value).trim()
    if (v === '') {
      callback(new Error('请输入时段名称'))
      return
    }
    if (v.length > SLOT_NAME_MAX_LENGTH) {
      callback(new Error(`时段名称最多 ${SLOT_NAME_MAX_LENGTH} 个字符`))
      return
    }
    callback()
  },
}

/**
 * 开始时间：必填 'HH:mm'（契约 §6.2；设计拟稿：el-time-select 下拉选择，文案「请选择开始时间」）。
 */
export const slotStartTimeRule: FormItemRule = {
  trigger: TRIGGER,
  validator: (_rule, value, callback) => {
    const v = textOf(value).trim()
    if (v === '') {
      callback(new Error('请选择开始时间'))
      return
    }
    if (!isHHmm(v)) {
      callback(new Error('开始时间格式应为 HH:mm'))
      return
    }
    callback()
  },
}

/**
 * 结束时间：必填 'HH:mm' 且须晚于开始时间（契约 §6.2：startTime < endTime）。
 * @param getStart 读取当前开始时间的函数（校验时实时取值，开始时间变化后可重新校验结束时间）
 */
export const slotEndTimeRule = (getStart: () => string): FormItemRule => {
  return {
    trigger: TRIGGER,
    validator: (_rule, value, callback) => {
      const v = textOf(value).trim()
      if (v === '') {
        callback(new Error('请选择结束时间'))
        return
      }
      if (!isHHmm(v)) {
        callback(new Error('结束时间格式应为 HH:mm'))
        return
      }
      const start = textOf(getStart()).trim()
      if (isHHmm(start) && v <= start) {
        callback(new Error('结束时间需晚于开始时间'))
        return
      }
      callback()
    },
  }
};
