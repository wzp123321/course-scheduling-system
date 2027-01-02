import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'

const elMessage = vi.hoisted(() => ({ warning: vi.fn(), error: vi.fn(), success: vi.fn(), info: vi.fn() }))
vi.mock('element-plus', () => ({ ElMessage: elMessage }))

const uploadImage = vi.hoisted(() => vi.fn())
vi.mock('@/api/file', () => ({ uploadImage }))

import ImageUpload from '../ImageUpload.vue'
import type { UploadResultVO } from '@/types/common'

const ElImage = defineComponent({
  name: 'ElImage',
  props: { src: String, fit: String, previewSrcList: Array, initialIndex: Number },
  setup(props) {
    return () => h('img', { src: props.src, class: 'el-image' })
  },
})

const ElIcon = defineComponent({
  name: 'ElIcon',
  setup(_, { slots }) {
    return () => h('i', {}, slots.default?.())
  },
})

interface RawFile {
  name: string
  size: number
}

const rawFile = (name: string, size = 100): RawFile => {
  return { name, size }
};

const uploaded = (id: number): UploadResultVO => ({
  id,
  url: `/uploads/${id}.jpg`,
  originalName: `${id}.jpg`,
  sizeBytes: 100,
})

const deferred = <T>() => {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
};

const mountUpload = (props: Record<string, unknown> = {}) => {
  const clearFiles = vi.fn()
  const ElUpload = defineComponent({
    name: 'ElUpload',
    props: { onChange: Function, autoUpload: Boolean, showFileList: Boolean, accept: String },
    setup(_, { expose }) {
      expose({ clearFiles })
      return () => h('div', { class: 'el-upload-stub' })
    },
  })
  const wrapper = mount(ImageUpload, {
    props: { modelValue: [], ...props },
    global: { components: { ElUpload, ElImage, ElIcon } },
  })
  return { wrapper, clearFiles, ElUpload }
};

const onChangeOf = (wrapper: ReturnType<typeof mountUpload>['wrapper']): (file: { raw?: RawFile }) => Promise<void> => {
  const upload = wrapper.findComponent({ name: 'ElUpload' })
  return upload.props('onChange') as (file: { raw?: RawFile }) => Promise<void>
};

const uploadOk = () =>
  uploadImage.mockResolvedValue({ id: 7, url: '/uploads/7.jpg', originalName: 'a.jpg', sizeBytes: 100 })

describe('components/ImageUpload 渲染', () => {
  it('渲染已上传缩略图、删除按钮与默认提示', () => {
    const { wrapper } = mountUpload({ modelValue: [uploaded(1), uploaded(2)] })
    const images = wrapper.findAll('img.el-image')
    expect(images.map((img) => img.attributes('src'))).toEqual(['/uploads/1.jpg', '/uploads/2.jpg'])
    expect(wrapper.findAll('.img-upload-del')).toHaveLength(2)
    expect(wrapper.find('.img-upload-tip').text()).toBe('最多 3 张，单张不超过 5 MB')
    expect(wrapper.find('.img-upload-add').exists()).toBe(true)
  })

  it('disabled 时隐藏上传入口与删除按钮，自定义 tip 仍显示；tip 优先于默认文案', () => {
    const { wrapper } = mountUpload({ modelValue: [uploaded(1)], disabled: true, tip: '仅教师可见' })
    expect(wrapper.find('.img-upload-add').exists()).toBe(false)
    expect(wrapper.findAll('.img-upload-del')).toHaveLength(0)
    expect(wrapper.find('.img-upload-tip').text()).toBe('仅教师可见')
  })

  it('达到 limit 时隐藏上传入口', () => {
    const { wrapper } = mountUpload({ modelValue: [uploaded(1), uploaded(2), uploaded(3)], limit: 3 })
    expect(wrapper.findComponent({ name: 'ElUpload' }).exists()).toBe(false)
    const { wrapper: wrapper2 } = mountUpload({ modelValue: [uploaded(1), uploaded(2)], limit: 3 })
    expect(wrapper2.findComponent({ name: 'ElUpload' }).exists()).toBe(true)
  })

  it('accept 透传给 el-upload', () => {
    const { wrapper } = mountUpload({ accept: 'image/png' })
    expect(wrapper.findComponent({ name: 'ElUpload' }).props('accept')).toBe('image/png')
  })
})

describe('components/ImageUpload 上传校验', () => {
  it('合法图片：调用接口、追加返回值、上报上传中状态并清理输入', async () => {
    uploadOk()
    const { wrapper, clearFiles } = mountUpload()
    const raw = rawFile('A.JPG', 100)
    await onChangeOf(wrapper)({ raw })

    expect(uploadImage).toHaveBeenCalledWith(raw)
    expect(wrapper.emitted('update:modelValue')).toEqual([
      [[expect.objectContaining({ id: 7, url: '/uploads/7.jpg' })]],
    ])
    expect(wrapper.emitted('uploading-change')).toEqual([[true], [false]])
    expect(clearFiles).toHaveBeenCalled()
  })

  it('扩展名不支持 / 大小为 0 / 超过上限时拦截并提示', async () => {
    uploadImage.mockReset()
    const { wrapper, clearFiles } = mountUpload({ maxSizeMb: 2 })
    const onChange = onChangeOf(wrapper)

    await onChange({ raw: rawFile('doc.pdf', 100) })
    expect(elMessage.warning).toHaveBeenLastCalledWith('仅支持 jpg / jpeg / png / webp / gif 图片，单张不超过 2 MB')

    await onChange({ raw: rawFile('empty.jpg', 0) })
    await onChange({ raw: rawFile('huge.jpg', 2 * 1024 * 1024 + 1) })
    expect(elMessage.warning).toHaveBeenCalledTimes(3)
    expect(uploadImage).not.toHaveBeenCalled()
    expect(clearFiles).toHaveBeenCalledTimes(3)
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('没有 raw 文件或禁用状态下静默清理输入、不上传', async () => {
    uploadImage.mockReset()
    const { wrapper, clearFiles } = mountUpload()
    const onChange = onChangeOf(wrapper)
    await onChange({})
    expect(clearFiles).toHaveBeenCalledTimes(1)
    expect(uploadImage).not.toHaveBeenCalled()

    await wrapper.setProps({ disabled: true })
    await onChange({ raw: rawFile('a.jpg') })
    expect(uploadImage).not.toHaveBeenCalled()
  })

  it('并发上传达到上限：第二张被拒绝并提示最多 N 张', async () => {
    const pending = deferred<UploadResultVO>()
    uploadImage.mockReset().mockReturnValueOnce(pending.promise)
    const { wrapper } = mountUpload({ modelValue: [uploaded(1), uploaded(2)], limit: 3 })
    const onChange = onChangeOf(wrapper)

    const first = onChange({ raw: rawFile('one.jpg') })
    await onChange({ raw: rawFile('two.jpg') })
    expect(elMessage.warning).toHaveBeenCalledWith('最多上传 3 张图片')
    expect(uploadImage).toHaveBeenCalledTimes(1)

    pending.resolve(uploaded(3))
    await first
    expect(wrapper.emitted('update:modelValue')).toEqual([
      [[uploaded(1), uploaded(2), uploaded(3)]],
    ])
  })

  it('上传失败：不追加、吞掉异常并复位上传中状态', async () => {
    uploadImage.mockReset().mockRejectedValueOnce(new Error('40005'))
    const { wrapper } = mountUpload()
    await expect(onChangeOf(wrapper)({ raw: rawFile('a.jpg') })).resolves.toBeUndefined()
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    expect(wrapper.emitted('uploading-change')).toEqual([[true], [false]])
  })
})

describe('components/ImageUpload 删除与清空', () => {
  it('点击删除只移除对应项', async () => {
    const { wrapper } = mountUpload({ modelValue: [uploaded(1), uploaded(2), uploaded(3)] })
    await wrapper.findAll('.img-upload-del')[1].trigger('click')
    expect(wrapper.emitted('update:modelValue')).toEqual([[[uploaded(1), uploaded(3)]]])

    await wrapper.setProps({ modelValue: [uploaded(1), uploaded(3)] })
    await wrapper.findAll('.img-upload-del')[0].trigger('click')
    expect(wrapper.emitted('update:modelValue')?.[1]).toEqual([[uploaded(3)]])
  })

  it('clear() 清空列表并清理输入；列表本来为空时不上抛', () => {
    const { wrapper, clearFiles } = mountUpload({ modelValue: [uploaded(1)] })
    ;(wrapper.vm as unknown as { clear: () => void }).clear()
    expect(wrapper.emitted('update:modelValue')).toEqual([[[]]])
    expect(clearFiles).toHaveBeenCalledTimes(1)

    const empty = mountUpload()
    ;(empty.wrapper.vm as unknown as { clear: () => void }).clear()
    expect(empty.wrapper.emitted('update:modelValue')).toBeUndefined()
  })
})

/** 保持 flushPromises 导入用于异步上传完成后的微任务刷新 */
describe('components/ImageUpload 异步完成', () => {
  it('upload 完成后上传中占位消失', async () => {
    uploadOk()
    const { wrapper } = mountUpload()
    await onChangeOf(wrapper)({ raw: rawFile('a.jpg') })
    await flushPromises()
    expect(wrapper.find('.img-upload-loading').exists()).toBe(false)
  })
})
