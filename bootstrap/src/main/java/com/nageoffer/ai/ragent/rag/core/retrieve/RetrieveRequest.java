package com.nageoffer.ai.ragent.rag.core.retrieve;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 向量检索请求参数：
 * - 支持基础 query + topK
 * - 指定目标知识库的向量集合
 * - 支持简单的 metadata 等值过滤（扩展用）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RetrieveRequest {

    /**
     * 用户自然语言问题 / 查询语句
     */
    private String query;

    /**
     * 返回 TopK，默认 5
     */
    @Builder.Default
    private int topK = 5;

    /**
     * 目标向量集合名称，PostgreSQL 检索通过该值筛选知识库
     */
    private String collectionName;

    /**
     * 元数据等值过滤条件（扩展项）：
     * - key 为 metadata 字段名
     * - value 为匹配值
     * 实现层可以根据 Map 自动拼接 Milvus Expr（AND 连接）。
     * <p>
     * 例如：
     * {"course": "linux", "topic": "logs"}
     */
    private Map<String, Object> metadataFilters;
}

