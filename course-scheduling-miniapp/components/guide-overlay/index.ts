/**
 * 小程序一次性 4 格导览遮罩组件（design D6 / tasks 3.2）。
 * 仅负责展示，关闭（右上 × 或「知道了」）统一 triggerEvent('close')，由宿主页决定是否 ack。
 */
Component({
  properties: {
    visible: {
      type: Boolean,
      value: false
    }
  },

  methods: {
    onClose() {
      this.triggerEvent('close');
    },

    /** 阻止遮罩层滚动穿透 */
    noop() {}
  }
});
