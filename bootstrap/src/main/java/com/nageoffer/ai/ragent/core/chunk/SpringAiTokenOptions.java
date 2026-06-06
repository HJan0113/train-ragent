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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Spring AI TokenTextSplitter 切分配置。
 *
 * @param chunkSize             目标 token 块大小
 * @param minChunkSizeChars     块最小字符数
 * @param minChunkLengthToEmbed 可用于向量化的最小块长度
 * @param maxNumChunks          最大分块数量
 * @param keepSeparator         是否保留分隔符
 * @param punctuationMarks      句子边界标点
 */
public record SpringAiTokenOptions(
        int chunkSize,
        int minChunkSizeChars,
        int minChunkLengthToEmbed,
        int maxNumChunks,
        boolean keepSeparator,
        List<Character> punctuationMarks
) implements ChunkingOptions {

    @Override
    public Map<String, Object> toConfigMap() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("chunkSize", chunkSize);
        config.put("minChunkSizeChars", minChunkSizeChars);
        config.put("minChunkLengthToEmbed", minChunkLengthToEmbed);
        config.put("maxNumChunks", maxNumChunks);
        config.put("keepSeparator", keepSeparator);
        config.put("punctuationMarks", punctuationMarks.stream().map(String::valueOf).toList());
        return config;
    }
}
