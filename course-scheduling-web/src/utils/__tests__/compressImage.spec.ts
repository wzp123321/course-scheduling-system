import { afterEach, describe, expect, it, vi } from 'vitest'
import { compressImageFile } from '../compressImage'

const bigFile = (name: string, size = 2 * 1024 * 1024): File => {
  const file = new File([new Uint8Array(1)], name, { type: 'image/jpeg' })
  Object.defineProperty(file, 'size', { value: size })
  return file
};

const mockCanvas = (width: number, height: number, blobBytes = 100) => {
  const drawImage = vi.fn()
  let canvasRef: HTMLCanvasElement | null = null
  vi.stubGlobal(
    'Image',
    class {
      naturalWidth = width
      naturalHeight = height
      onload: (() => void) | null = null
      onerror: (() => void) | null = null
      set src(_value: string) {
        queueMicrotask(() => this.onload?.())
      }
    },
  )
  vi.stubGlobal('URL', {
    ...URL,
    createObjectURL: vi.fn(() => 'blob:mock'),
    revokeObjectURL: vi.fn(),
  })
  const ctx = { fillStyle: '', fillRect: vi.fn(), drawImage }
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(ctx as unknown as CanvasRenderingContext2D)
  // 需通过 this 捕获 canvas 实例（coding-standard §四例外）
  vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation(function (this: HTMLCanvasElement, cb) {
    canvasRef = this
    cb(new Blob([new Uint8Array(blobBytes)], { type: 'image/jpeg' }))
  })
  return { drawImage, getCanvas: () => canvasRef }
};

afterEach(() => {
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('utils/compressImage', () => {
  it('≤1MB、gif 原样返回，不启动压缩', async () => {
    const small = bigFile('small.png', 500 * 1024)
    const gif = bigFile('anim.gif', 3 * 1024 * 1024)
    expect(await compressImageFile(small)).toBe(small)
    expect(await compressImageFile(gif)).toBe(gif)
  })

  it('大图长边缩至 1600px 并输出更小的 jpg', async () => {
    const original = bigFile('photo.png', 2 * 1024 * 1024)
    const { drawImage, getCanvas } = mockCanvas(4000, 3000)

    const result = await compressImageFile(original)
    expect(result.name).toBe('photo.jpg')
    expect(result.type).toBe('image/jpeg')
    expect(result.size).toBe(100)
    expect(drawImage).toHaveBeenCalledTimes(1)
    expect(getCanvas()?.width).toBe(1600)
    expect(getCanvas()?.height).toBe(1200)
  })

  it('压缩后不更小时保留原文件', async () => {
    const original = bigFile('photo.jpg', 2 * 1024 * 1024)
    mockCanvas(1000, 800, 3 * 1024 * 1024)
    expect(await compressImageFile(original)).toBe(original)
  })
})
