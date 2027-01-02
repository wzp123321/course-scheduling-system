/**
 * 防抖（设计拟稿：搜索防抖默认 300ms，见 frontend-design §3.9.3）。
 * 返回函数附带 `cancel()`（取消未触发调用）与 `flush()`（立即执行待触发调用）。
 */
export type Debounced<F extends (...args: never[]) => unknown> = F & {
  cancel(): void
  flush(): void
}

export const debounce = <F extends (...args: never[]) => unknown>(fn: F, wait = 300): Debounced<F> => {
  let timer: ReturnType<typeof setTimeout> | null = null
  let pendingArgs: Parameters<F> | null = null

  const invoke = (): void => {
    if (!pendingArgs) return
    const args = pendingArgs
    pendingArgs = null
    fn(...args)
  }

  const debounced = (...args: Parameters<F>): void => {
    pendingArgs = args
    if (timer !== null) clearTimeout(timer)
    timer = setTimeout(() => {
      timer = null
      invoke()
    }, wait)
  }

  const cancel = (): void => {
    if (timer !== null) {
      clearTimeout(timer)
      timer = null
    }
    pendingArgs = null
  }

  const flush = (): void => {
    if (timer !== null) {
      clearTimeout(timer)
      timer = null
    }
    invoke()
  }

  return Object.assign(debounced, { cancel, flush }) as Debounced<F>
};
