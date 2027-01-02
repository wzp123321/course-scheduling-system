/** 小程序上传前压缩：>1MB 压缩、≤1MB 跳过、失败回退原路径。 */
import { compressImagePath } from '../utils/compress';

const getFileInfo = jest.fn();
const wxMock: Record<string, jest.Mock> = {
  getFileSystemManager: jest.fn(() => ({ getFileInfo })),
  compressImage: jest.fn()
};
(globalThis as unknown as { wx: unknown }).wx = wxMock;

beforeEach(() => {
  jest.clearAllMocks();
});

describe('utils/compress.compressImagePath', () => {
  test('≤1MB 不压缩，直接返回原路径', async () => {
    getFileInfo.mockImplementation(({ success }) => success({ size: 500 * 1024 }));
    await expect(compressImagePath('wxfile://a.jpg')).resolves.toBe('wxfile://a.jpg');
    expect(wxMock.compressImage).not.toHaveBeenCalled();
  });

  test('>1MB 调 wx.compressImage 并用压缩后路径', async () => {
    getFileInfo.mockImplementation(({ success }) => success({ size: 3 * 1024 * 1024 }));
    wxMock.compressImage.mockImplementation(({ success }) => success({ tempFilePath: 'wxfile://a-compressed.jpg' }));
    await expect(compressImagePath('wxfile://a.jpg')).resolves.toBe('wxfile://a-compressed.jpg');
    expect(wxMock.compressImage).toHaveBeenCalledWith(
      expect.objectContaining({ src: 'wxfile://a.jpg', quality: 80 })
    );
  });

  test('getFileInfo 或压缩失败时回退原路径', async () => {
    getFileInfo.mockImplementation(({ fail }) => fail({ errMsg: 'fail' }));
    await expect(compressImagePath('wxfile://a.jpg')).resolves.toBe('wxfile://a.jpg');

    getFileInfo.mockImplementation(({ success }) => success({ size: 2 * 1024 * 1024 }));
    wxMock.compressImage.mockImplementation(({ fail }) => fail({ errMsg: 'fail' }));
    await expect(compressImagePath('wxfile://a.jpg')).resolves.toBe('wxfile://a.jpg');
  });
});
