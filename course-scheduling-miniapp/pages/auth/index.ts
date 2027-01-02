/**
 * 授权绑定页（tasks 3.1）。
 * 流程：wx.login 取 code → 手机号 + 密码表单 → /api/auth/wechat/bind
 * 成功后持久化 JWT 与教师信息并直达今日课表；已有 JWT 进入页面先续期校验。
 * 错误分支口径（契约 §2.2b / design.md §2）：
 * - 40106 手机号未注册、40102 密码错误/退避、40904 微信已绑定其他账号、40003 客户端缺陷。
 * 纯函数（表单校验 / 错误文案）置于 Page 注册之前，供 tests/bind-form.test.ts 独立单测。
 */
import { wechatBind, refreshToken } from '../../api/auth';
import { getToken, setToken, setTeacher } from '../../utils/auth';
import { ApiError } from '../../utils/request';
import { isTechnicalMessage } from '../../utils/error';

// ---------- 纯函数（可独立单测） ----------

export interface BindFormErrors {
  phone: string;
  password: string;
}

/** 绑定表单校验：手机号非空且 ^1\d{10}$，密码非空（契约 §2.2b） */
export const validateBindForm = (phone: string, password: string): BindFormErrors => {
  const phoneTrimmed = (phone || '').trim();
  const passwordTrimmed = (password || '').trim();
  return {
    phone: phoneTrimmed
      ? /^1\d{10}$/.test(phoneTrimmed)
        ? ''
        : '请输入正确的 11 位手机号'
      : '请输入手机号',
    password: passwordTrimmed ? '' : '请输入电脑端登录密码'
  };
};

/** 绑定失败错误码 → 用户文案映射（契约 §1.2 / §2.2b；40003 由请求层已单独提示） */
export const bindErrorText = (err: Pick<ApiError, 'code' | 'message'>): string => {
  switch (err.code) {
    case 40106:
      return '该手机号尚未注册，请先在电脑端注册教师账号';
    case 40102:
      return '手机号或密码错误，连续失败后需等待 60 秒再试';
    case 40904:
      return '该微信已绑定其他账号，请先用原账号登录后在「我的」页解绑';
    case 40104:
      return '微信授权失败，请重新提交';
    case 40105:
      return '当前环境暂不支持微信登录，请稍后再试';
    case 40003:
      return '客户端版本异常，请更新小程序';
    case 40101:
      return '登录状态已失效，请重新绑定';
    case 42901:
      return '操作太频繁，请稍后再试';
    default: {
      const message = err.message || '';
      if (!message || isTechnicalMessage(message)) {
        return '绑定失败，请稍后重试';
      }
      return message;
    }
  }
};

// ---------- 页面逻辑 ----------

if (typeof Page === 'function') {
  Page({
    data: {
      /** auth：授权落地页；bind：手机号密码绑定表单 */
      step: 'auth' as 'auth' | 'bind',
      /** 已有 JWT 时进入页面的续期校验中 */
      checking: false,
      /** 绑定提交中（防重入） */
      loading: false,
      wxCode: '',
      phone: '',
      password: '',
      phoneError: '',
      passwordError: '',
      submitError: ''
    },

    onLoad() {
      this.validateExistingSession();
    },

    /** 已有 JWT：静默续期成功则直达今日课表，失败清态回落授权页 */
    validateExistingSession() {
      const oldToken = getToken();
      if (!oldToken) {
        return;
      }
      this.setData({ checking: true });
      refreshToken(oldToken)
        .then((result) => {
          setToken(result.token);
          setTeacher(result.teacher);
          wx.reLaunch({ url: '/pages/today/index' });
        })
        .catch(() => {
          // 续期失败（过期/非法）统一回落授权页；提示已由请求层弹出
          this.setData({ checking: false });
        });
    },

    /** 微信授权登录：wx.login 取一次性 code，成功进入绑定表单 */
    onWechatAuth() {
      if (this.data.checking || this.data.loading) {
        return;
      }
      wx.login({
        success: (res) => {
          if (!res.code) {
            wx.showToast({ title: '微信授权失败，请重试', icon: 'none' });
            return;
          }
          this.setData({ wxCode: res.code, step: 'bind' });
        },
        fail: () => {
          wx.showToast({ title: '微信授权失败，请重试', icon: 'none' });
        }
      });
    },

    onPhoneInput(e: WechatMiniprogram.Input) {
      this.setData({ phone: e.detail.value, phoneError: '' });
    },

    onPasswordInput(e: WechatMiniprogram.Input) {
      this.setData({ password: e.detail.value, passwordError: '' });
    },

    /** 提交绑定：loading 先置位再 await，try/finally 复位（防重入） */
    onSubmit() {
      if (this.data.loading) {
        return;
      }
      const { phone, password } = this.data;
      const errors = validateBindForm(phone, password);
      this.setData({
        phoneError: errors.phone,
        passwordError: errors.password,
        submitError: ''
      });
      if (errors.phone || errors.password) {
        return;
      }
      this.setData({ loading: true });
      this.doBind(phone.trim(), password);
    },

    doBind(phone: string, password: string) {
      const startLogin = (code: string) => {
        wechatBind(code, phone, password)
          .then((result) => {
            setToken(result.token);
            setTeacher(result.teacher);
            wx.reLaunch({ url: '/pages/today/index' });
          })
          .catch((err: ApiError) => {
            // 40104 说明 code 已失效：清掉让下次提交重新 wx.login 取新 code
            const patch: Record<string, string | boolean> = {
              loading: false,
              submitError: bindErrorText(err)
            };
            if (err.code === 40104) {
              patch.wxCode = '';
            }
            this.setData(patch);
          });
      };
      if (this.data.wxCode) {
        startLogin(this.data.wxCode);
        return;
      }
      // 初次授权未取到 code（或已失效）：提交时兜底重新取
      wx.login({
        success: (res) => {
          if (res.code) {
            this.setData({ wxCode: res.code });
            startLogin(res.code);
          } else {
            this.setData({ loading: false, submitError: '微信授权失败，请重试' });
          }
        },
        fail: () => {
          this.setData({ loading: false, submitError: '微信授权失败，请重试' });
        }
      });
    }
  });
}
