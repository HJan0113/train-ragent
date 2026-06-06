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
 */package com.nageoffer.ai.ragent.core.chunk.strategy;

import cn.hutool.core.util.IdUtil;
import com.nageoffer.ai.ragent.core.chunk.ChunkingMode;
import com.nageoffer.ai.ragent.core.chunk.ChunkingOptions;
import com.nageoffer.ai.ragent.core.chunk.ChunkingStrategy;
import com.nageoffer.ai.ragent.core.chunk.SpringAiTokenOptions;
import com.nageoffer.ai.ragent.core.chunk.VectorChunk;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于 Spring AI TokenTextSplitter 的可选分块策略。
 */
@Component
public class SpringAiTokenTextChunker implements ChunkingStrategy {

    @Override
    public ChunkingMode getType() {
        return ChunkingMode.SPRING_AI_TOKEN;
    }

    @Override
    public List<VectorChunk> chunk(String text, ChunkingOptions config) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }

        SpringAiTokenOptions opts = (SpringAiTokenOptions) config;
        TokenTextSplitter splitter = TokenTextSplitter.builder()
                .withChunkSize(opts.chunkSize())
                .withMinChunkSizeChars(opts.minChunkSizeChars())
                .withMinChunkLengthToEmbed(opts.minChunkLengthToEmbed())
                .withMaxNumChunks(opts.maxNumChunks())
                .withKeepSeparator(opts.keepSeparator())
                .withPunctuationMarks(opts.punctuationMarks())
                .build();

        List<Document> documents = splitter.split(new Document(text));
        final int[] index = {0};
        return documents.stream()
                .filter(document -> StringUtils.hasText(document.getText()))
                .map(document -> VectorChunk.builder()
                        .chunkId(IdUtil.getSnowflakeNextIdStr())
                        .index(index[0]++)
                        .content(document.getText())
                        .metadata(copyMetadata(document.getMetadata()))
                        .build())
                .toList();
    }

    private Map<String, Object> copyMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return Map.of();
        }
        return new HashMap<>(metadata);
    }
}
