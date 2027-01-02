// 视觉值来源约束（coding-standard.md §十一）：页面 / 组件样式只用主题变量与既有档位，新增裸色值/字号码位阻断
// 主题变量定义在 app.wxss 的 page 选择器下（stylelint 忽略该文件）。
const existingFontSizes = [
  '22rpx',
  '24rpx',
  '26rpx',
  '28rpx',
  '30rpx',
  '32rpx',
  '34rpx',
  '36rpx',
  '40rpx',
  '44rpx',
  '52rpx',
  '64rpx',
];

const existingRadii = [
  '0',
  '6rpx',
  '8rpx',
  '10rpx',
  '12rpx',
  '16rpx',
  '24rpx',
  '28rpx',
  '50%',
  '999rpx',
  '24rpx 24rpx 0 0',
  '28rpx 28rpx 0 0',
];

export default {
  ignoreFiles: ['node_modules/**', 'app.wxss'],
  rules: {
    'declaration-property-value-allowed-list': {
      '/^(color|background|background-color|border|border-color|border-top|border-bottom|border-left|border-right|outline-color|box-shadow)$/': [
        '/var\\(--/',
        'transparent',
        'currentColor',
        'inherit',
        'none',
        '0',
        '/^1rpx solid transparent$/',
      ],
      'font-size': ['/var\\(--/', 'inherit', ...existingFontSizes],
      'border-radius': ['/var\\(--/', 'inherit', ...existingRadii],
    },
  },
};
