package com.nageoffer.ai.ragent.rag.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 意图层级枚举
 * 用于表示知识库中意图的层级结构
 */
@Getter
@RequiredArgsConstructor
public enum IntentLevel {

    /**
     * 顶层：课程实训 / 平台操作
     */
    DOMAIN(0),

    /**
     * 第二层：Linux 运维 / 数据库建模
     */
    CATEGORY(1),

    /**
     * 第三层：日志排查 / SQL 查询
     */
    TOPIC(2);

    private final int code;

    /**
     * 根据编码获取对应的意图层级
     *
     * @param code 层级编码
     * @return 对应的IntentLevel枚举值，如果code为null或不存在则返回null
     */
    public static IntentLevel fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (IntentLevel e : values()) {
            if (e.code == code) {
                return e;
            }
        }
        return null;
    }

    /**
     * 返回枚举的名称
     *
     * @return 枚举名称字符串
     */
    @Override
    public String toString() {
        return name();
    }
}
