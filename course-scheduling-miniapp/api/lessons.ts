/**
 * 课次写操作与课后记录接口（契约 §7.3.1–§7.3.3 / §7.5 / §12.1）。
 * 请假 reasonType / reasonDetail 必填口径以契约 §11.3 为准。
 */
import {
  request,
  BASE_URL,
  SOURCE_CLIENT,
  showErrorOnce,
  redirectToAuth,
  refreshAccessToken,
  ApiError
} from '../utils/request';
import {
  CompleteLessonPayload,
  LeaveLessonPayload,
  LessonAction,
  LessonDetail,
  LessonNote,
  LessonNoteInput,
  PartialLessonPayload,
  UploadResult
} from '../types/index';
import { clearSession, getToken } from '../utils/auth';

/** §7.2 课次详情：LessonDetailVO（含时段快照、实上/少上与折价、note、operationLogs） */
export function fetchLessonDetail(id: number): Promise<LessonDetail> {
  return request<LessonDetail>(`/api/lessons/${id}`, 'POST', {});
}

/**
 * §7.2.1 批量取课后记录：一次最多 100 个课次；只返回当前教师名下已有记录的课次（按 lessonId 升序）。
 * 月度「实际上课」展开学生时一次取回该生多节课的记录，替代逐节拉课次详情。
 */
export function fetchLessonNotes(lessonIds: number[]): Promise<LessonNote[]> {
  return request<LessonNote[]>('/api/lessons/notes/batch', 'POST', { lessonIds });
}

/** §7.3.1 一键完成 */
export function completeLesson(id: number, payload?: CompleteLessonPayload): Promise<LessonAction> {
  return request<LessonAction>(`/api/lessons/${id}/complete`, 'POST', payload ?? {});
}

/** §7.3.2 部分上课：actualMinutes 必填（1 ≤ 值 < plannedMinutes），折价由服务端计算 */
export function partialLesson(id: number, payload: PartialLessonPayload): Promise<LessonAction> {
  return request<LessonAction>(`/api/lessons/${id}/partial`, 'POST', payload);
}

/** §7.3.3 + §11.3 请假：reasonType（启用项）与 reasonDetail（1–500 字）必填 */
export function leaveLesson(id: number, payload: LeaveLessonPayload): Promise<LessonAction> {
  return request<LessonAction>(`/api/lessons/${id}/leave`, 'POST', payload);
}

/** §7.5.1 补录课后记录（课次须无记录，已有 → 40903） */
export function saveLessonNote(id: number, payload: LessonNoteInput): Promise<LessonNote> {
  return request<LessonNote>(`/api/lessons/${id}/note`, 'POST', payload);
}

/** §7.5.2 修改 / 覆盖已有课后记录 */
export function updateLessonNote(id: number, payload: LessonNoteInput): Promise<LessonNote> {
  return request<LessonNote>(`/api/lessons/${id}/note/update`, 'POST', payload);
}

/** §12.1 图片上传：multipart/form-data，字段名 file，成功返回附件 id 供 attachmentIds 绑定 */
export function uploadImage(filePath: string): Promise<UploadResult> {
  return uploadImageOnce(filePath, true);
}

/** 上传实现：401 时复用请求层单飞刷新换新令牌后重传一次，仍失败才清会话回授权页。 */
function uploadImageOnce(filePath: string, allowRefresh: boolean): Promise<UploadResult> {
  return new Promise<UploadResult>((resolve, reject) => {
    const header: Record<string, string> = { 'X-Source-Client': SOURCE_CLIENT };
    const token = getToken();
    if (token) {
      header.Authorization = `Bearer ${token}`;
    }
    wx.uploadFile({
      url: `${BASE_URL}/api/files/upload`,
      filePath,
      name: 'file',
      header,
      success(res) {
        if (res.statusCode === 401) {
          if (allowRefresh && token) {
            refreshAccessToken(token).then((newToken) => {
              if (!newToken) {
                clearSession();
                redirectToAuth();
                reject(buildUploadUnauthorized());
                return;
              }
              uploadImageOnce(filePath, false).then(resolve, reject);
            });
            return;
          }
          clearSession();
          redirectToAuth();
          reject(buildUploadUnauthorized());
          return;
        }
        try {
          const body = JSON.parse(res.data) as { code: number; message: string; data: UploadResult };
          if (body.code === 0) {
            resolve(body.data);
            return;
          }
          if (body.code === 40003) {
            showErrorOnce('客户端版本异常，请更新小程序');
          } else if (body.message) {
            showErrorOnce(body.message);
          }
          reject({
            code: body.code,
            message: body.message,
            httpStatus: res.statusCode,
            isSourceClientInvalid: body.code === 40003,
            isUnauthorized: body.code === 40101
          } as ApiError);
        } catch {
          showErrorOnce('服务异常，请稍后重试');
          reject({
            code: 50000,
            message: '上传响应解析失败',
            httpStatus: res.statusCode,
            isSourceClientInvalid: false,
            isUnauthorized: false
          } as ApiError);
        }
      },
      fail(err) {
        showErrorOnce('网络异常，请稍后重试');
        reject({
          code: 50000,
          message: err.errMsg || '网络异常',
          httpStatus: 0,
          isSourceClientInvalid: false,
          isUnauthorized: false
        } as ApiError);
      }
    });
  });
}

function buildUploadUnauthorized(): ApiError {
  return {
    code: 40101,
    message: '登录已过期，请重新绑定',
    httpStatus: 401,
    isSourceClientInvalid: false,
    isUnauthorized: true
  };
}
