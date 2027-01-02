// 编码规范落地（coding-standard.md §十一）：函数声明默认 const 箭头、禁 any/var/eval/console/debugger/for...in/通配导入
import tsPlugin from '@typescript-eslint/eslint-plugin';
import tsParser from '@typescript-eslint/parser';

const commonRules = {
  'func-style': ['error', 'expression', { allowArrowFunctions: true }],
  'prefer-arrow-callback': 'error',
  'prefer-template': 'error',
  'no-new-object': 'error',
  'no-var': 'error',
  'no-eval': 'error',
  'no-console': ['error', { allow: ['error', 'warn'] }],
  'no-debugger': 'error',
  'no-restricted-syntax': ['error', 'ForInStatement'],
  'no-restricted-imports': [
    'error',
    {
      paths: [{ name: 'lodash', message: '请使用 lodash-es' }],
      patterns: [{ group: ['lodash/*'], message: '请使用 lodash-es/*' }],
    },
  ],
};

const tsRules = {
  '@typescript-eslint/no-explicit-any': 'error',
  '@typescript-eslint/no-var-requires': 'error',
  '@typescript-eslint/naming-convention': [
    'error',
    { selector: 'variable', format: ['camelCase', 'PascalCase', 'UPPER_CASE'], leadingUnderscore: 'allow' },
    { selector: 'function', format: ['camelCase'] },
    { selector: 'typeLike', format: ['PascalCase'] },
  ],
};

export default [
  {
    ignores: ['node_modules/**', 'coverage/**', 'typings/**'],
  },
  {
    files: ['**/*.ts'],
    languageOptions: {
      parser: tsParser,
      ecmaVersion: 'latest',
      sourceType: 'module',
    },
    plugins: { '@typescript-eslint': tsPlugin },
    rules: { ...commonRules, ...tsRules },
  },
];
