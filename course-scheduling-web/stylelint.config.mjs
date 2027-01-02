// 视觉值来源约束（coding-standard.md §十一 + ui-theme-baseline）：页面样式仅用主题变量与既有档位，新增任意裸值阻断
const existingFontSizes = [
  '10.5px', '11.5px', '12px', '12.5px', '13px', '13.5px', '14px', '15px',
  '16px', '17px', '20px', '22px', '24px', '26px', '30px', '0.92em',
];
const existingRadii = [
  '0', '2px', '3px', '4px', '5px', '6px', '8px', '10px', '14px', '20px', '50%', '999px',
  '5px 5px 2px 2px', '0 5px 0 5px',
];

export default {
  ignoreFiles: ['dist/**', 'node_modules/**', 'src/styles/**'],
  overrides: [
    {
      files: ['**/*.vue'],
      customSyntax: 'postcss-html',
    },
  ],
  rules: {
    'declaration-property-value-allowed-list': {
      '/^(color|background|background-color|border|border-color|border-top|border-bottom|border-left|border-right|outline-color|fill|stroke|box-shadow)$/': [
        '/var\\(--/',
        'transparent',
        'currentColor',
        'inherit',
        'none',
        '0',
      ],
      'font-size': ['/var\\(--/', 'inherit', ...existingFontSizes],
      'border-radius': ['/var\\(--/', 'inherit', ...existingRadii],
    },
  },
};
