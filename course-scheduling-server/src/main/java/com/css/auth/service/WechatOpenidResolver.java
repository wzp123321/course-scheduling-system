package com.css.auth.service;

/**
 * 微信授权凭证换取 openid（小程序 wx.login 的 code → openid）。
 * 独立成接口：联调前可用测试替身替换，不依赖真实微信服务；未配置 AppID/AppSecret 的环境由实现类抛 40105。
 */
public interface WechatOpenidResolver {

    /**
     * 用临时登录凭证 code 换取 openid。
     *
     * @param code wx.login 返回的 code
     * @return openid（非空）
     * @throws com.css.common.web.BizException 40105 未配置微信登录；40104 凭证无效或微信接口不可用
     */
    String resolveOpenid(String code);
}
