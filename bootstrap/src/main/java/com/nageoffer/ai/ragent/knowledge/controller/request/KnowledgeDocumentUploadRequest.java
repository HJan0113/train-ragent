package com.nageoffer.ai.ragent.knowledge.controller.request;

import lombok.Data;

@Data
public class KnowledgeDocumentUploadRequest {

    /**
     * 来源类型：file / url
     */
    private String sourceType;

    /**
     * 来源位置（URL）
     */
    private String sourceLocation;

    /**
     * 是否开启定时拉取
     */
    private Boolean scheduleEnabled;

    /**
     * 定时表达式（cron）
     */
    private String scheduleCron;

    /**
     * 处理模式：chunk
     */
    private String processMode;

    /**
     * 分块策略：fixed_size / structure_aware / spring_ai_token
     */
    private String chunkStrategy;

    /**
     * 分块参数JSON
     */
    private String chunkConfig;
}
