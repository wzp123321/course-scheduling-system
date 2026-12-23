package com.css.agent.policy;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

/**
 * 助手消息隐私元数据：当本轮把电话/地址/备注/课后记录原文交给模型时，
 * 在最终助手消息 meta_json 写 sentSensitiveData=true 与固定提示，供前端展示。
 */
@Component
public class AgentPrivacyMetaPolicy {

    public static final String PRIVACY_NOTICE = "部分电话/地址/备注/课后记录文本已交给模型处理";
    public static final String FIELD_SENT_SENSITIVE = "sentSensitiveData";
    public static final String FIELD_PRIVACY_NOTICE = "privacyNotice";

    /**
     * 在现有 meta 上写入隐私标记（不覆盖其他字段）。
     */
    public ObjectNode apply(ObjectNode meta, boolean sentSensitiveData) {
        ObjectNode target = meta == null ? JsonNodeFactory.instance.objectNode() : meta;
        target.put(FIELD_SENT_SENSITIVE, sentSensitiveData);
        if (sentSensitiveData) {
            target.put(FIELD_PRIVACY_NOTICE, PRIVACY_NOTICE);
        } else {
            target.remove(FIELD_PRIVACY_NOTICE);
        }
        return target;
    }

    public ObjectNode sensitiveMeta() {
        return apply(null, true);
    }

    public boolean sentSensitiveData(ObjectNode meta) {
        return meta != null && meta.path(FIELD_SENT_SENSITIVE).asBoolean(false);
    }
}
