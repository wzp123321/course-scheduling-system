/**
 * 「我的」页（tasks 3.2）：只读展示教师姓名、绑定手机号、微信绑定状态；
 * 解绑微信（确认 → 清本地会话 → 回授权页）与退出登录；前往 Web 后台仅文案引导。
 * 页面不含建档 / 排课 / 收款 / 退费任何入口。
 * 纯函数（掩码 / 状态文案）置于 Page 注册之前，供 tests/bind-form.test.ts 单测。
 */
import { logout, wechatUnbind } from '../../api/auth';
import { fetchMe } from '../../api/teachers';
import { getTeacher, setTeacher, clearSession } from '../../utils/auth';
import { maskPhone } from '../../utils/format';

// ---------- 纯函数（可独立单测） ----------

/** 微信绑定状态文案：openid 非空即已绑定 */
export const wechatBoundText = (openid: string | null): string => {
  return openid ? '已绑定' : '未绑定';
};

// ---------- 页面逻辑 ----------

if (typeof Page === 'function') {
  Page({
    data: {
      name: '',
      phoneMasked: '',
      wechatBound: '',
      submitting: false,
      /** 新手指引弹层（复用今日页首次 4 格导览组件，重看不写已读标记） */
      guideVisible: false
    },

    onShow() {
      const teacher = getTeacher();
      if (!teacher) {
        wx.reLaunch({ url: '/pages/auth/index' });
        return;
      }
      this.setData({
        name: teacher.name,
        phoneMasked: maskPhone(teacher.phone),
        wechatBound: wechatBoundText(teacher.openid)
      });
      // 静默刷新最新教师信息，刷新本地缓存的绑定状态
      fetchMe()
        .then((latest) => {
          setTeacher(latest);
          this.setData({
            name: latest.name,
            phoneMasked: maskPhone(latest.phone),
            wechatBound: wechatBoundText(latest.openid)
          });
        })
        .catch(() => {
          // 失败保留本地缓存展示；401 由请求层统一处理跳转
        });
    },

    /** 重看新手指引：直接展示同一 4 格导览弹层，关闭不写已读标记 */
    onOpenGuide() {
      this.setData({ guideVisible: true });
    },

    onCloseGuide() {
      this.setData({ guideVisible: false });
    },

    /** 前往 Web 后台：仅文案引导，无跳转目标 */
    onGoAdmin() {
      wx.showToast({
        title: '请使用电脑浏览器访问管理后台',
        icon: 'none',
        duration: 2200
      });
    },

    /** 解绑微信：确认弹窗 → wechatUnbind → 清本地会话 → 回授权页 */
    onUnbind() {
      if (this.data.submitting) {
        return;
      }
      wx.showModal({
        title: '解绑微信',
        content: '解绑后需重新微信授权并绑定手机号才能登录小程序',
        confirmText: '解绑',
        success: (res) => {
          if (!res.confirm) {
            return;
          }
          this.setData({ submitting: true });
          wechatUnbind()
            .then(() => {
              clearSession();
              wx.reLaunch({ url: '/pages/auth/index' });
            })
            .catch(() => {
              this.setData({ submitting: false });
            });
        }
      });
    },

    /** 退出登录：先请求服务端吊销令牌（失败不阻塞），再清本地会话回授权页 */
    onLogout() {
      wx.showModal({
        title: '退出登录',
        content: '退出后需要重新微信授权并绑定手机号',
        confirmText: '退出',
        success: (res) => {
          if (!res.confirm) {
            return;
          }
          logout()
            .catch(() => undefined)
            .then(() => {
              clearSession();
              wx.reLaunch({ url: '/pages/auth/index' });
            });
        }
      });
    }
  });
}
