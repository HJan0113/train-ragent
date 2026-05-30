package com.nageoffer.ai.ragent.core.chunk;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 文档分块策略枚举
 * 定义将文档内容切分成块的不同策略，适用于不同的文档类型和场景
 * 策略值使用小写 snake_case，如 fixed_size、structure_aware、spring_ai_token
 * <p>
 * 每个枚举常量实现两个 abstract 方法，负责构建类型安全的 ChunkingOptions
 */
@Getter
public enum ChunkingMode {

    /**
     * 固定大小切分 - 按固定字符数或token数切分
     */
    FIXED_SIZE("fixed_size", "固定大小", true) {
        @Override
        public ChunkingOptions createOptions(Map<String, Object> config) {
            return new FixedSizeOptions(
                    toInt(config, "chunkSize", 512),
                    toInt(config, "overlapSize", 128));
        }
    },

    /**
     * 对Markdown友好的切分 - 保留Markdown结构
     */
    STRUCTURE_AWARE("structure_aware", "语义感知（Markdown友好）", true) {
        @Override
        public ChunkingOptions createOptions(Map<String, Object> config) {
            int targetChars = toInt(config, "targetChars", 1400);
            int overlapChars = toInt(config, "overlapChars", 0);
            int maxChars = toInt(config, "maxChars", 1800);
            int minChars = toInt(config, "minChars", 600);
            validateTextBoundaryOptions(targetChars, overlapChars, maxChars, minChars);
            return new TextBoundaryOptions(targetChars, overlapChars, maxChars, minChars);
        }
    },

    /**
     * Spring AI TokenTextSplitter 切分。
     */
    SPRING_AI_TOKEN("spring_ai_token", "Spring AI Token 分块", true) {
        @Override
        public ChunkingOptions createOptions(Map<String, Object> config) {
            return new SpringAiTokenOptions(
                    toInt(config, "chunkSize", defaultSpringAiChunkSize()),
                    toInt(config, "minChunkSizeChars", defaultSpringAiMinChunkSizeChars()),
                    toInt(config, "minChunkLengthToEmbed", defaultSpringAiMinChunkLengthToEmbed()),
                    toInt(config, "maxNumChunks", defaultSpringAiMaxNumChunks()),
                    toBool(config, "keepSeparator", defaultSpringAiKeepSeparator()),
                    toCharacterList(config, "punctuationMarks", defaultSpringAiPunctuationMarks()));
        }
    };

    private final String value;
    private final String label;
    private final boolean visible;

    private static int defaultSpringAiChunkSize() {
        return 800;
    }

    private static int defaultSpringAiMinChunkSizeChars() {
        return 350;
    }

    private static int defaultSpringAiMinChunkLengthToEmbed() {
        return 5;
    }

    private static int defaultSpringAiMaxNumChunks() {
        return 10000;
    }

    private static boolean defaultSpringAiKeepSeparator() {
        return true;
    }

    private static List<Character> defaultSpringAiPunctuationMarks() {
        return List.of('。', '！', '？', '；', '.', '!', '?', ';');
    }

    private static void validateTextBoundaryOptions(int targetChars, int overlapChars, int maxChars, int minChars) {
        if (targetChars <= 0) {
            throw new IllegalArgumentException("结构感知分块参数 targetChars 必须大于 0");
        }
        if (maxChars <= 0) {
            throw new IllegalArgumentException("结构感知分块参数 maxChars 必须大于 0");
        }
        if (minChars < 0) {
            throw new IllegalArgumentException("结构感知分块参数 minChars 不能小于 0");
        }
        if (overlapChars < 0) {
            throw new IllegalArgumentException("结构感知分块参数 overlapChars 不能小于 0");
        }
        if (minChars > targetChars || targetChars > maxChars) {
            throw new IllegalArgumentException("结构感知分块参数必须满足 minChars <= targetChars <= maxChars");
        }
    }

    ChunkingMode(String value, String label, boolean visible) {
        this.value = value;
        this.label = label;
        this.visible = visible;
    }

    /**
     * 获取该模式的默认配置参数（用于 API 返回和配置校验）
     * 从 createOptions 派生，默认值只维护一份
     */
    public Map<String, Object> getDefaultConfig() {
        return createOptions(Map.of()).toConfigMap();
    }

    /**
     * 从 DB/JSON 存储的原始配置构建类型安全的 ChunkingOptions
     *
     * @param config 原始配置 Map（来自 DB JSON 解析）
     */
    public abstract ChunkingOptions createOptions(Map<String, Object> config);

    // ============ 解析工具 ============

    static int toInt(Map<String, Object> config, String key, int defaultValue) {
        if (config == null) return defaultValue;
        Object value = config.get(key);
        if (value == null) return defaultValue;
        if (value instanceof Number num) return num.intValue();
        if (value instanceof String str && !str.isBlank()) {
            try {
                return Integer.parseInt(str.trim());
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    static boolean toBool(Map<String, Object> config, String key, boolean defaultValue) {
        if (config == null) return defaultValue;
        Object value = config.get(key);
        if (value == null) return defaultValue;
        if (value instanceof Boolean bool) return bool;
        if (value instanceof String str && !str.isBlank()) {
            String normalized = str.trim().toLowerCase();
            if ("true".equals(normalized) || "1".equals(normalized) || "yes".equals(normalized)) return true;
            if ("false".equals(normalized) || "0".equals(normalized) || "no".equals(normalized)) return false;
        }
        return defaultValue;
    }

    static List<Character> toCharacterList(Map<String, Object> config, String key, List<Character> defaultValue) {
        if (config == null) return defaultValue;
        Object value = config.get(key);
        if (value == null) return defaultValue;
        List<Character> parsed = new ArrayList<>();
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                appendCharacter(parsed, item);
            }
        } else if (value instanceof String str) {
            String trimmed = str.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                trimmed = trimmed.substring(1, trimmed.length() - 1);
            }
            for (String item : trimmed.split(",")) {
                appendCharacter(parsed, stripQuotes(item.trim()));
            }
        } else {
            appendCharacter(parsed, value);
        }
        return parsed.isEmpty() ? defaultValue : List.copyOf(parsed);
    }

    private static void appendCharacter(List<Character> target, Object value) {
        if (value == null) return;
        if (value instanceof Character ch) {
            target.add(ch);
            return;
        }
        String str = stripQuotes(String.valueOf(value).trim());
        if (!str.isEmpty()) {
            target.add(str.charAt(0));
        }
    }

    private static String stripQuotes(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }

    @JsonCreator
    public static ChunkingMode fromValue(String value) {
        if (value == null) {
            return null;
        }
        String normalized = normalize(value);
        for (ChunkingMode strategy : values()) {
            if (strategy.value.equalsIgnoreCase(normalized) || strategy.name().equalsIgnoreCase(normalized)) {
                return strategy;
            }
        }
        throw new IllegalArgumentException("Unknown chunk strategy: " + value);
    }

    private static String normalize(String value) {
        String trimmed = value.trim();
        String lower = trimmed.toLowerCase();
        return lower.replace('-', '_');
    }

    @JsonValue
    public String getValue() {
        return value;
    }
}
