// 应用入口：全局状态仅保留教师信息缓存，令牌持久化见 utils/auth.ts。
App({
  onLaunch() {
    // 启动不做自动跳转：tabBar 页面各自在 onShow 校验登录态，
    // 未登录统一由 request 层 401 分支或页面守卫带到 pages/auth/index。
  },
  globalData: {}
});
