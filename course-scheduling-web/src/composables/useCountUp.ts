import { onBeforeUnmount, ref, watch, type Ref } from 'vue'

/** easeOutCubic：数字滚动的缓动曲线，起步快、收尾缓 */
const easeOutCubic = (t: number): number => {
  const clamped = t < 0 ? 0 : t > 1 ? 1 : t
  return 1 - Math.pow(1 - clamped, 3)
};

interface CountUpOptions {
  /** 单次滚动时长（毫秒），默认 1100ms */
  duration?: number
  /** 数值格式化（如金额加 ¥ 与千分位）；展示层直接渲染返回值 */
  format?: (value: number) => string
}

/**
 * KPI 数字滚动：目标值变化时从当前显示值平滑滚动至新值。
 * prefers-reduced-motion 生效时直接显示最终值，不做动画。
 */
export const useCountUp = (target: Ref<number>, options: CountUpOptions = {}) => {
  const { duration = 1100, format } = options
  const prefersReducedMotion =
    typeof window !== 'undefined' && typeof window.matchMedia === 'function'
      ? window.matchMedia('(prefers-reduced-motion: reduce)')
      : null

  const current = ref(0)
  const display = ref(format ? format(0) : '0')
  let rafId = 0
  let startValue = 0

  const render = (value: number): void => {
    current.value = value
    display.value = format ? format(value) : String(Math.round(value))
  };

  const stop = (): void => {
    if (rafId) {
      cancelAnimationFrame(rafId)
      rafId = 0
    }
  };

  const animateTo = (to: number): void => {
    stop()
    if (prefersReducedMotion?.matches || duration <= 0) {
      render(to)
      return
    }
    const from = current.value
    if (from === to) {
      render(to)
      return
    }
    startValue = from
    const startedAt = performance.now()
    const step = (now: number): void => {
      const progress = (now - startedAt) / duration
      render(from + (to - startValue) * easeOutCubic(progress))
      if (progress < 1) {
        rafId = requestAnimationFrame(step)
      } else {
        rafId = 0
        render(to)
      }
    }
    rafId = requestAnimationFrame(step)
  };

  watch(target, (value) => animateTo(value), { immediate: true })

  onBeforeUnmount(stop)

  return { display, current }
};
