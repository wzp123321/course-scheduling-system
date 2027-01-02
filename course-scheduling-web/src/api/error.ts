import type { FieldError } from '@/types/common'

/** 统一业务错误：code 为契约 §1.2 的业务错误码；网络 / HTTP 异常用 -1 兜底 */
export class ApiError extends Error {
  code: number
  data: unknown
  httpStatus?: number

  constructor(code: number, message: string, data: unknown = null, httpStatus?: number) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.data = data
    this.httpStatus = httpStatus
  }

  /** code=40001 且 data 携带 { fieldErrors: FieldError[] } 时返回字段错误列表 */
  get fieldErrors(): FieldError[] {
    if (this.data && typeof this.data === 'object') {
      const raw = (this.data as { fieldErrors?: unknown }).fieldErrors
      if (Array.isArray(raw)) {
        return raw.filter(
          (item): item is FieldError =>
            !!item &&
            typeof item === 'object' &&
            typeof (item as FieldError).field === 'string' &&
            typeof (item as FieldError).message === 'string',
        )
      }
    }
    return []
  }

  get isFieldValidation(): boolean {
    return this.code === 40001 && this.fieldErrors.length > 0
  }
}

/** ApiError 且为 40001 字段校验错误时转为 { [field]: message }，否则返回 null */
export const toFieldErrorMap = (err: unknown): Record<string, string> | null => {
  if (!(err instanceof ApiError) || !err.isFieldValidation) return null
  const map: Record<string, string> = {}
  for (const item of err.fieldErrors) {
    if (!(item.field in map)) map[item.field] = item.message
  }
  return map
};
