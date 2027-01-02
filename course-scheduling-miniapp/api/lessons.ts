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
  createApiError,
  ApiError
} from '../utils/request';
import { compressImagePath } from '../utils/compress';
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
import { friendlyErrorText } from '../utils/error';
import { BIZ_CODE, HTTP_STATUS } from '../utils/constants';

/** §7.2 课次详情：LessonDetailVO（含时段快照、实上/少上与折价、note、operationLogs） */
export const fetchLessonDetail = (id: number): Promise<LessonDetail> => {
  return request<LessonDetail>(`/api/lessons/${id}`, 'POST', {});
};

/**
 * §7.2.1 批量取课后记录：一次最多 100 个课次；只返回当前教师名下已有记录的课次（按 lessonId 升序）。
 * 月度「实际上课」展开学生时一次取回该生多节课的记录，替代逐节拉课次详情。
 */
export const fetchLessonNotes = (lessonIds: number[]): Promise<LessonNote[]> => {
  return request<LessonNote[]>('/api/lessons/notes/batch', 'POST', { lessonIds });
};

/** §7.3.1 一键完成 */
export const completeLesson = (id: number, payload?: CompleteLessonPayload): Promise<LessonAction> => {
  return request<LessonAction>(`/api/lessons/${id}/complete`, 'POST', payload ?? {});
};

/** §7.3.2 部分上课：actualMinutes 必填（1 ≤ 值 < plannedMinutes），折价由服务端计算 */
export const partialLesson = (id: number, payload: PartialLessonPayload): Promise<LessonAction> => {
  return request<LessonAction>(`/api/lessons/${id}/partial`, 'POST', payload);
};

/** §7.3.3 + §11.3 请假：reasonType（启用项）与 reasonDetail（1–500 字）必填 */
export const leaveLesson = (id: number, payload: LeaveLessonPayload): Promise<LessonAction> => {
  return request<LessonAction>(`/api/lessons/${id}/leave`, 'POST', payload);
};

/** §7.5.1 补录课后记录（课次须无记录，已有 → 40903） */
export const saveLessonNote = (id: number, payload: LessonNoteInput): Promise<LessonNote> => {
  return request<LessonNote>(`/api/lessons/${id}/note`, 'POST', payload);
};

/** §7.5.2 修改 / 覆盖已有课后记录 */
export const updateLessonNote = (id: number, payload: LessonNoteInput): Promise<LessonNote> => {
  return request<LessonNote>(`/api/lessons/${id}/note/update`, 'POST', payload);
};

/** §12.1 图片上传：multipart/form-data，字段名 file，成功返回附件 id 供 attachmentIds 绑定 */
export const uploadImage = async (filePath: string): Promise<UploadResult> => {
  return uploadImageOnce(await compressImagePath(filePath), true);
};

/** 拼上传请求头：带当前令牌与来源端标识 */
const buildUploadHeader = (token: string): Record<string, string> => {
  const header: Record<string, string> = { 'X-Source-Client': SOURCE_CLIENT };
  if (token) {
    header.Authorization = `Bearer ${token}`;
  }
  return header;
};

/** 发一次上传请求（不处理 401 与业务码） */
const postUploadFile = (
  filePath: string,
  header: Record<string, string>
): Promise<{ statusCode: number; data: string }> => {
  return new Promise((resolve, reject) => {
    wx.uploadFile({
      url: `${BASE_URL}/api/files/upload`,
      filePath,
      name: 'file',
      header,
      success: (res) => resolve({ statusCode: res.statusCode, data: res.data }),
      fail: () => {
        const friendly = friendlyErrorText({ code: BIZ_CODE.INTERNAL_ERROR, httpStatus: 0 });
        showErrorOnce(friendly);
        reject(createApiError(BIZ_CODE.INTERNAL_ERROR, friendly, 0));
      }
    });
  });
};

/** 解析上传响应体：成功返回附件结果，业务失败弹提示并抛出 */
const parseUploadBody = (statusCode: number, raw: string): UploadResult => {
  try {
    const body = JSON.parse(raw) as { code: number; message: string; data: UploadResult };
    if (body.code === BIZ_CODE.OK) {
      return body.data;
    }
    const friendly = friendlyErrorText(body);
    showErrorOnce(friendly);
    throw createApiError(body.code, friendly, statusCode);
  } catch (err) {
    if (err !== null && typeof err === 'object' && 'httpStatus' in err) {
      throw err;
    }
    // 响应体不是合法 JSON（或缺少 code）：按系统异常兜底，不透出解析细节
    const friendly = friendlyErrorText({ code: BIZ_CODE.INTERNAL_ERROR });
    showErrorOnce(friendly);
    throw createApiError(BIZ_CODE.INTERNAL_ERROR, friendly, statusCode);
  }
};

/** 上传实现：401 时复用请求层单飞刷新换新令牌后重传一次，仍失败才清会话回授权页。 */
const uploadImageOnce = async (
  filePath: string,
  allowRefresh: boolean
): Promise<UploadResult> => {
  const token = getToken();
  const res = await postUploadFile(filePath, buildUploadHeader(token));
  if (res.statusCode === HTTP_STATUS.UNAUTHORIZED) {
    if (allowRefresh && token) {
      const newToken = await refreshAccessToken(token);
      if (newToken) {
        return uploadImageOnce(filePath, false);
      }
    }
    clearSession();
    redirectToAuth();
    throw buildUploadUnauthorized();
  }
  return parseUploadBody(res.statusCode, res.data);
};

const buildUploadUnauthorized = (): ApiError => {
  return {
    code: BIZ_CODE.UNAUTHENTICATED,
    message: '登录已过期，请重新绑定',
    httpStatus: HTTP_STATUS.UNAUTHORIZED,
    isSourceClientInvalid: false,
    isUnauthorized: true
  };
};
