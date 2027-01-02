import { request } from './request'
import type { UploadResultVO } from '@/types/common'

/**
 * #43 POST /api/files/upload 图片上传（契约 §12.1）
 * multipart/form-data，表单字段 `file`；单张 ≤ 5 MB，扩展名 jpg/jpeg/png/webp/gif。
 * 成功返回 UploadResultVO（id 用于业务提交时的 attachmentIds，url 用于展示）。
 * 失败提示由请求层统一弹出（如 40005 类型/大小不合规）。
 */
export const uploadImage = (file: File, onProgress?: (percent: number) => void): Promise<UploadResultVO> => {
  const form = new FormData()
  form.append('file', file)
  return request.upload<UploadResultVO>('/files/upload', form, {
    onUploadProgress: (e) => {
      if (e.total) onProgress?.(Math.round((e.loaded / e.total) * 100))
    },
  })
};
