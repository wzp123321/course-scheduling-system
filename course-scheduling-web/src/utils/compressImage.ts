/**
 * 上传前图片压缩：长边 ≤ 1600px，转为 JPEG（质量 0.8），保留白底避免透明变黑。
 * ≤ 1MB、gif 动图或运行环境不支持 canvas 时原样返回；压缩后反而更大也原样返回。
 */
const MAX_EDGE = 1600
const QUALITY = 0.8
const MIN_COMPRESS_BYTES = 1024 * 1024
const COMPRESSIBLE_EXT = /\.(jpe?g|png|webp)$/i

const loadImage = (url: string): Promise<HTMLImageElement> => {
  return new Promise((resolve, reject) => {
    const img = new Image()
    img.onload = () => resolve(img)
    img.onerror = () => reject(new Error('image load failed'))
    img.src = url
  })
};

const canvasToBlob = (canvas: HTMLCanvasElement): Promise<Blob | null> => {
  return new Promise((resolve) => {
    canvas.toBlob((blob) => resolve(blob), 'image/jpeg', QUALITY)
  })
};

export const compressImageFile = async (file: File): Promise<File> => {
  if (file.size <= MIN_COMPRESS_BYTES || !COMPRESSIBLE_EXT.test(file.name)) return file
  if (typeof Image === 'undefined' || typeof document === 'undefined' || typeof HTMLCanvasElement === 'undefined') {
    return file
  }
  if (typeof URL.createObjectURL !== 'function') return file

  const url = URL.createObjectURL(file)
  try {
    const img = await loadImage(url)
    const { naturalWidth: width, naturalHeight: height } = img
    if (!width || !height) return file
    const scale = Math.min(1, MAX_EDGE / Math.max(width, height))
    const canvas = document.createElement('canvas')
    canvas.width = Math.round(width * scale)
    canvas.height = Math.round(height * scale)
    const ctx = canvas.getContext('2d')
    if (!ctx) return file
    ctx.fillStyle = '#ffffff'
    ctx.fillRect(0, 0, canvas.width, canvas.height)
    ctx.drawImage(img, 0, 0, canvas.width, canvas.height)
    const blob = await canvasToBlob(canvas)
    if (!blob || blob.size >= file.size) return file
    const name = `${file.name.replace(/\.[^.]+$/, '')}.jpg`
    return new File([blob], name, { type: 'image/jpeg' })
  } catch {
    return file
  } finally {
    URL.revokeObjectURL(url)
  }
};
