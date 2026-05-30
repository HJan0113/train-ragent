package com.nageoffer.ai.ragent.rag.core.intent;

import cn.hutool.core.util.StrUtil;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * NodeScore 过滤工具类
 * 统一 KB / MCP 意图的过滤逻辑，避免多处重复定义
 */
@NoArgsConstructor(access = lombok.AccessLevel.PRIVATE)
public final class NodeScoreFilters {

    /**
     * 过滤 MCP 类型意图（node 非空、kind=MCP、mcpToolId 非空）
     * <p>
     * 注意：不做 score 下限过滤，调用方应确保输入已经过 INTENT_MIN_SCORE 筛选
     */
    public static List<NodeScore> mcp(List<NodeScore> scores) {
        return scores.stream()
                .filter(ns -> ns.getNode() != null && ns.getNode().isMCP())
                .filter(ns -> StrUtil.isNotBlank(ns.getNode().getMcpToolId()))
                .toList();
    }

    /**
     * 过滤 KB 类型意图（node 非空、kind 为 null 或 KB）
     * <p>
     * 注意：不做 score 下限过滤，调用方应确保输入已经过 INTENT_MIN_SCORE 筛选
     */
    public static List<NodeScore> kb(List<NodeScore> scores) {
        return scores.stream()
                .filter(ns -> ns.getNode() != null && ns.getNode().isKB())
                .toList();
    }

    /**
     * 过滤 KB 类型意图并限制最低分数
     */
    public static List<NodeScore> kb(List<NodeScore> scores, double minScore) {
        return scores.stream()
                .filter(ns -> ns.getScore() >= minScore)
                .filter(ns -> ns.getNode() != null && ns.getNode().isKB())
                .toList();
    }
}
