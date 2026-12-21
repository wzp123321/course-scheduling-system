import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { debounce } from '../debounce'

describe('utils/debounce', () => {
  beforeEach(() => {
    vi.useFakeTimers()
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it('延迟执行并合并连续调用，仅用最后一次参数', () => {
    const spy = vi.fn()
    const fn = debounce(spy, 300)
    fn('a')
    fn('b')
    fn('c')
    expect(spy).not.toHaveBeenCalled()
    vi.advanceTimersByTime(299)
    expect(spy).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1)
    expect(spy).toHaveBeenCalledTimes(1)
    expect(spy).toHaveBeenCalledWith('c')
  })

  it('默认等待 300ms（设计拟稿）', () => {
    const spy = vi.fn()
    const fn = debounce(spy)
    fn()
    vi.advanceTimersByTime(299)
    expect(spy).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1)
    expect(spy).toHaveBeenCalledTimes(1)
  })

  it('执行后可再次触发', () => {
    const spy = vi.fn()
    const fn = debounce(spy, 100)
    fn(1)
    vi.advanceTimersByTime(100)
    fn(2)
    vi.advanceTimersByTime(100)
    expect(spy).toHaveBeenCalledTimes(2)
    expect(spy).toHaveBeenNthCalledWith(1, 1)
    expect(spy).toHaveBeenNthCalledWith(2, 2)
  })

  it('cancel 取消待执行调用', () => {
    const spy = vi.fn()
    const fn = debounce(spy, 100)
    fn()
    fn.cancel()
    vi.advanceTimersByTime(500)
    expect(spy).not.toHaveBeenCalled()
  })

  it('flush 立即执行待执行调用，且计时器到点后不重复触发', () => {
    const spy = vi.fn()
    const fn = debounce(spy, 100)
    fn('x')
    fn.flush()
    expect(spy).toHaveBeenCalledTimes(1)
    expect(spy).toHaveBeenCalledWith('x')
    vi.advanceTimersByTime(200)
    expect(spy).toHaveBeenCalledTimes(1)
    // 没有待执行调用时 flush 为空操作
    fn.flush()
    expect(spy).toHaveBeenCalledTimes(1)
  })
})
