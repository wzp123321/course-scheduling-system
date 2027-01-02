/** 小程序图片上传前压缩：>1MB 用 wx.compressImage(quality 80)，失败回退原路径。 */

const COMPRESS_MIN_BYTES = 1024 * 1024;
const COMPRESS_QUALITY = 80;

export const compressImagePath = (filePath: string): Promise<string> => {
  return new Promise((resolve) => {
    const fs = typeof wx.getFileSystemManager === 'function' ? wx.getFileSystemManager() : null;
    if (!fs || typeof wx.compressImage !== 'function') {
      resolve(filePath);
      return;
    }
    fs.getFileInfo({
      filePath,
      success(info) {
        if (info.size <= COMPRESS_MIN_BYTES) {
          resolve(filePath);
          return;
        }
        wx.compressImage({
          src: filePath,
          quality: COMPRESS_QUALITY,
          success(compressed) {
            resolve(compressed.tempFilePath || filePath);
          },
          fail() {
            resolve(filePath);
          }
        });
      },
      fail() {
        resolve(filePath);
      }
    });
  });
};
