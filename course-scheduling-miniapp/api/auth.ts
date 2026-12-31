/**
 * 授权相关接口（契约 §2.2 / §2.2a / §2.2b / §2.2c）。
 * 登录 / 绑定 / 续期为公开端点，无需 Authorization；绑定后由调用方写入本地会话。
 */
import { request } from '../utils/request';
import { setTeacher } from '../utils/auth';
import { LoginResult, Teacher } from '../types/index';

/** 引导已读场景（契约 POST /api/teachers/me/guide-ack） */
export type GuideScene = 'ADMIN_CHECKLIST' | 'WORKBENCH' | 'MINIAPP';

/** §2.2 手机号密码登录（小程序侧兜底登录方式，复用 Web 端同一接口） */
export function phoneLogin(phone: string, password: string): Promise<LoginResult> {
  return request<LoginResult>('/api/auth/login', 'POST', { phone, password });
}

/** §2.2b 微信绑定并登录：code 为 wx.login 临时凭证 */
export function wechatBind(
  code: string,
  phone: string,
  password: string
): Promise<LoginResult> {
  return request<LoginResult>('/api/auth/wechat/bind', 'POST', {
    code,
    phone,
    password
  });
}

/** §2.2c 解绑微信（需登录） */
export function wechatUnbind(): Promise<null> {
  return request<null>('/api/auth/wechat/unbind', 'POST', {});
}

/** §2.2a 令牌续期：旧 JWT（可已过期）换新 JWT */
export function refreshToken(oldToken: string): Promise<LoginResult> {
  return request<LoginResult>('/api/auth/refresh', 'POST', { token: oldToken });
}

/**
 * 引导已读标记（POST /api/teachers/me/guide-ack，幂等，响应更新后的 TeacherVO）。
 * 成功后写回本地教师缓存（utils/auth.setTeacher）；失败静默（不弹全局提示），由调用方吞掉不阻塞操作。
 */
export function ackGuide(scene: GuideScene): Promise<Teacher> {
  return request<Teacher>(
    '/api/teachers/me/guide-ack',
    'POST',
    { scene },
    { silent: true }
  ).then((teacher) => {
    if (teacher) {
      setTeacher(teacher);
    }
    return teacher;
  });
}
