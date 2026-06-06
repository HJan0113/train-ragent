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
 */package com.nageoffer.ai.ragent.infra.springai;

import lombok.NoArgsConstructor;

/**
 * 「codex」Spring AI 适配层使用的独立 provider id，避免覆盖现有模型客户端。
 */
@NoArgsConstructor(access = lombok.AccessLevel.PRIVATE)
public final class SpringAiProviderIds {

    public static final String BAI_LIAN = "spring-ai-bailian";
    public static final String SILICON_FLOW = "spring-ai-siliconflow";
    public static final String OLLAMA = "spring-ai-ollama";
}
