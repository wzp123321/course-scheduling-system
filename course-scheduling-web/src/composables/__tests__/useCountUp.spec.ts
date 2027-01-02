import { describe, expect, it, vi } from 'vitest'
import { nextTick, ref } from 'vue'
import { useCountUp } from '../useCountUp'

/** 把 rAF 压成同步队列，逐帧推进固定步长，便于断言缓动终点 */
const stubRaf = (stepMs = 100): void => {
  let now = 0
  vi.stubGlobal('performance', { now: () => now })
  vi.stubGlobal('requestAnimationFrame', (cb: (t: number) => void) => {
    now += stepMs
    cb(now)
    return now
  })
  vi.stubGlobal('cancelAnimationFrame', vi.fn())
};

describe('composables/useCountUp KPI 数字滚动', () => {
  it('目标值出现后滚动至终点并按 format 渲染', async () => {
    stubRaf()
    const target = ref(0)
    const { display } = useCountUp(target, { duration: 500, format: (v) => `¥${Math.round(v)}` })

    target.value = 65
    await nextTick()
    // rAF 同步推进：最终帧 progress >= 1，display 应停在真实值
    expect(display.value).toBe('¥65')
    vi.unstubAllGlobals()
  })

  it('目标值变化时从当前值重滚至新值', async () => {
    stubRaf()
    const target = ref(12)
    const { display, current } = useCountUp(target, { duration: 500 })
    expect(display.value).toBe('12')
    expect(current.value).toBe(12)

    target.value = 128
    await nextTick()
    expect(display.value).toBe('128')
    expect(current.value).toBe(128)
    vi.unstubAllGlobals()
  })

  it('prefers-reduced-motion 生效时跳过动画直接显示最终值', async () => {
    vi.stubGlobal(
      'matchMedia',
      vi.fn().mockReturnValue({ matches: true }),
    )
    const target = ref(42)
    const { display } = useCountUp(target, { duration: 500 })
    await nextTick()
    expect(display.value).toBe('42')
    vi.unstubAllGlobals()
  })
})
