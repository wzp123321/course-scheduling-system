/* eslint-disable @typescript-eslint/no-explicit-any -- 测试夹具说明：Page/Component 配置与页面实例为运行时对象，mock 需动态结构 */
/**
 * 一次性 4 格导览遮罩组件（components/guide-overlay）单测：
 * 仅负责展示与关闭事件，不自行写入已读标记（由宿主页决定是否 ack）。
 */
interface ComponentInstance {
  triggerEvent: jest.Mock;
  [key: string]: any;
}

let componentConfig: {
  properties: { visible: { type: unknown; value: boolean } };
  methods: { onClose: (this: ComponentInstance) => void; noop: () => void };
};

beforeAll(() => {
  (globalThis as unknown as { Component: (cfg: typeof componentConfig) => void }).Component = (
    cfg
  ) => {
    componentConfig = cfg;
  };
  require('../components/guide-overlay/index');
});

describe('components/guide-overlay', () => {
  test('visible 属性默认隐藏', () => {
    expect(componentConfig.properties.visible.value).toBe(false);
  });

  test('关闭（右上 × 或「知道了」）统一抛出 close 事件，不做其他副作用', () => {
    const triggerEvent = jest.fn();
    const ctx: ComponentInstance = { triggerEvent };
    componentConfig.methods.onClose.call(ctx);
    expect(triggerEvent).toHaveBeenCalledWith('close');
    expect(triggerEvent).toHaveBeenCalledTimes(1);
  });

  test('遮罩 noop 仅占位阻止冒泡，不抛错', () => {
    expect(() => componentConfig.methods.noop()).not.toThrow();
  });
});
