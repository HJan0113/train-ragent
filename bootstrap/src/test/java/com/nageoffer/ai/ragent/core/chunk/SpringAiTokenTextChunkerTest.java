/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */package com.nageoffer.ai.ragent.core.chunk;

import com.nageoffer.ai.ragent.core.chunk.strategy.FixedSizeTextChunker;
import com.nageoffer.ai.ragent.core.chunk.strategy.SpringAiTokenTextChunker;
import com.nageoffer.ai.ragent.core.chunk.strategy.StructureAwareTextChunker;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpringAiTokenTextChunkerTest {

    @Test
    void springAiTokenDefaultConfigContainsExpectedKeys() {
        Map<String, Object> defaultConfig = ChunkingMode.SPRING_AI_TOKEN.getDefaultConfig();

        assertThat(defaultConfig).containsOnlyKeys(
                "chunkSize",
                "minChunkSizeChars",
                "minChunkLengthToEmbed",
                "maxNumChunks",
                "keepSeparator",
                "punctuationMarks");
        assertThat(defaultConfig.get("chunkSize")).isEqualTo(800);
        assertThat(defaultConfig.get("keepSeparator")).isEqualTo(true);
    }

    @Test
    void springAiTokenChunkerSplitsLongTextAndBuildsVectorChunks() {
        SpringAiTokenTextChunker chunker = new SpringAiTokenTextChunker();
        SpringAiTokenOptions options = (SpringAiTokenOptions) ChunkingMode.SPRING_AI_TOKEN.createOptions(Map.of(
                "chunkSize", 20,
                "minChunkSizeChars", 1,
                "minChunkLengthToEmbed", 1,
                "maxNumChunks", 100,
                "keepSeparator", true
        ));
        String text = "这是一个用于测试 Spring AI Token 分块的长段落。".repeat(80);

        List<VectorChunk> chunks = chunker.chunk(text, options);

        assertThat(chunks).hasSizeGreaterThan(1);
        for (int i = 0; i < chunks.size(); i++) {
            VectorChunk chunk = chunks.get(i);
            assertThat(chunk.getIndex()).isEqualTo(i);
            assertThat(chunk.getChunkId()).isNotBlank();
            assertThat(chunk.getContent()).isNotBlank();
        }
    }

    @Test
    void springAiTokenOptionsParseChinesePunctuationMarks() {
        SpringAiTokenOptions options = (SpringAiTokenOptions) ChunkingMode.SPRING_AI_TOKEN.createOptions(Map.of(
                "punctuationMarks", List.of("。", "！", "？")
        ));

        assertThat(options.punctuationMarks()).containsExactly('。', '！', '？');
    }

    @Test
    void springAiTokenOptionsParseJsonArrayStringPunctuationMarks() {
        SpringAiTokenOptions options = (SpringAiTokenOptions) ChunkingMode.SPRING_AI_TOKEN.createOptions(Map.of(
                "punctuationMarks", "[\"。\", \"！\", \"？\"]"
        ));

        assertThat(options.punctuationMarks()).containsExactly('。', '！', '？');
    }

    @Test
    void existingFixedSizeAndStructureAwareStrategiesStillWork() {
        FixedSizeTextChunker fixedSizeTextChunker = new FixedSizeTextChunker();
        List<VectorChunk> fixedChunks = fixedSizeTextChunker.chunk(
                "abcdefg",
                new FixedSizeOptions(3, 1));

        assertThat(fixedChunks).hasSizeGreaterThan(1);
        assertThat(ChunkingMode.FIXED_SIZE.getDefaultConfig()).containsOnlyKeys("chunkSize", "overlapSize");

        StructureAwareTextChunker structureAwareTextChunker = new StructureAwareTextChunker();
        List<VectorChunk> structureChunks = structureAwareTextChunker.chunk(
                "# 标题\n\n第一段内容。\n\n第二段内容。",
                new TextBoundaryOptions(10, 0, 20, 1));

        assertThat(structureChunks).isNotEmpty();
        assertThat(ChunkingMode.STRUCTURE_AWARE.getDefaultConfig())
                .containsOnlyKeys("targetChars", "overlapChars", "maxChars", "minChars");
    }

    @Test
    void structureAwareUsesTargetAsSoftLimitBeforeMax() {
        StructureAwareTextChunker chunker = new StructureAwareTextChunker();
        String paragraph = "a".repeat(120);
        String text = String.join("\n\n", paragraph, paragraph, paragraph, paragraph);

        List<VectorChunk> chunks = chunker.chunk(text, new TextBoundaryOptions(250, 0, 500, 1));

        assertThat(chunks).hasSize(2);
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.getContent().length()).isLessThan(300));
    }

    @Test
    void structureAwareRejectsConflictingSizeRange() {
        assertThatThrownBy(() -> ChunkingMode.STRUCTURE_AWARE.createOptions(Map.of(
                "targetChars", 300,
                "overlapChars", 0,
                "maxChars", 800,
                "minChars", 600
        )))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("minChars <= targetChars <= maxChars");
    }
}
