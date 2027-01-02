/**
 * 授权绑定 / 「我的」纯函数单测（tasks 3.1–3.2）：
 * - 绑定表单校验（手机号格式、非空）
 * - 绑定错误分支文案映射（40106 / 40102 / 40904 / 40003 / 40104 / 40105 / 40101 / 兜底）
 * - 手机号掩码与微信绑定状态文案
 */
import {
  validateBindForm,
  bindErrorText,
  BindFormErrors
} from '../pages/auth/index';
import { maskPhone } from '../utils/format';
import { wechatBoundText } from '../pages/mine/index';

describe('validateBindForm（契约 §2.2b：phone ^1\\d{10}$，password 非空）', () => {
  test('手机号与密码均合法 → 无错误', () => {
    const errors: BindFormErrors = validateBindForm('13800136204', '12345678');
    expect(errors.phone).toBe('');
    expect(errors.password).toBe('');
  });

  test('手机号为空 → 提示输入手机号', () => {
    expect(validateBindForm('', '12345678').phone).toBe('请输入手机号');
    expect(validateBindForm('   ', '12345678').phone).toBe('请输入手机号');
  });

  test('手机号格式非法（位数 / 前缀）→ 提示格式错误', () => {
    expect(validateBindForm('1380013620', 'p').phone).toBe('请输入正确的 11 位手机号');
    expect(validateBindForm('23800136204', 'p').phone).toBe('请输入正确的 11 位手机号');
    expect(validateBindForm('1380013620a', 'p').phone).toBe('请输入正确的 11 位手机号');
  });

  test('密码为空（含纯空格）→ 提示输入密码', () => {
    expect(validateBindForm('13800136204', '').password).toBe('请输入电脑端登录密码');
    expect(validateBindForm('13800136204', '  ').password).toBe('请输入电脑端登录密码');
  });

  test('两者均为空 → 同时给出两处错误', () => {
    const errors = validateBindForm('', '');
    expect(errors.phone).toBe('请输入手机号');
    expect(errors.password).toBe('请输入电脑端登录密码');
  });
});

describe('bindErrorText（契约 §1.2 / §2.2b 错误口径）', () => {
  test('40106 手机号未注册 → 引导先在电脑端注册', () => {
    expect(bindErrorText({ code: 40106, message: 'x' })).toBe(
      '该手机号尚未注册，请先在电脑端注册教师账号'
    );
  });

  test('40102 密码错误 / 退避 → 统一口径文案', () => {
    expect(bindErrorText({ code: 40102, message: '手机号或密码错误' })).toBe(
      '手机号或密码错误，连续失败后需等待 60 秒再试'
    );
  });

  test('40904 微信已绑定其他账号', () => {
    expect(bindErrorText({ code: 40904, message: 'x' })).toContain('该微信已绑定其他账号');
  });

  test('40003 客户端缺陷单独提示', () => {
    expect(bindErrorText({ code: 40003, message: 'x' })).toBe('客户端版本异常，请更新小程序');
  });

  test('40104 微信授权失败 / 40105 环境未配置', () => {
    expect(bindErrorText({ code: 40104, message: 'x' })).toContain('微信授权失败');
    expect(bindErrorText({ code: 40105, message: 'x' })).toContain('微信登录');
  });

  test('40101 未认证 → 重新绑定', () => {
    expect(bindErrorText({ code: 40101, message: 'x' })).toContain('重新绑定');
  });

  test('未知错误码 → 透出后端 message', () => {
    expect(bindErrorText({ code: 50000, message: '服务异常' })).toBe('服务异常');
  });

  test('未知错误码且无 message → 兜底文案', () => {
    expect(bindErrorText({ code: 50000, message: '' })).toBe('绑定失败，请稍后重试');
  });
});

describe('maskPhone / wechatBoundText', () => {
  test('11 位手机号掩码：中间 4 位打码', () => {
    expect(maskPhone('13800136204')).toBe('138****6204');
  });

  test('非 11 位原样返回，空串安全', () => {
    expect(maskPhone('12345')).toBe('12345');
    expect(maskPhone('')).toBe('');
  });

  test('openid 非空 → 已绑定；空 → 未绑定', () => {
    expect(wechatBoundText('o-abc')).toBe('已绑定');
    expect(wechatBoundText(null)).toBe('未绑定');
    expect(wechatBoundText('')).toBe('未绑定');
  });
});
