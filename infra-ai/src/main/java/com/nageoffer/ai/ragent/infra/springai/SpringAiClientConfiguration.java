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

import com.nageoffer.ai.ragent.infra.chat.ChatClient;
import com.nageoffer.ai.ragent.infra.embedding.EmbeddingClient;
import com.nageoffer.ai.ragent.infra.springai.chat.SpringAiChatClient;
import com.nageoffer.ai.ragent.infra.springai.embedding.SpringAiEmbeddingClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Executor;

/**
 * 「codex」Spring AI 适配 Bean 配置，默认关闭，仅在显式配置开关打开时加入现有模型路由。
 */
@Configuration
public class SpringAiClientConfiguration {

    /**
     * 「codex」注册百炼 Chat 适配客户端，复用 OpenAI-compatible 协议但模型配置与原系统一致。
     */
    @Bean("springAiBaiLianChatClient")
    @ConditionalOnProperty(prefix = "ai.spring-ai.chat", name = "enabled", havingValue = "true")
    public ChatClient springAiBaiLianChatClient(@Qualifier("modelStreamExecutor") Executor modelStreamExecutor) {
        return new SpringAiChatClient(SpringAiProviderIds.BAI_LIAN, modelStreamExecutor);
    }

    /**
     * 「codex」注册硅基流动 Chat 适配客户端，复用 OpenAI-compatible 协议但不使用 OpenAI 模型配置。
     */
    @Bean("springAiSiliconFlowChatClient")
    @ConditionalOnProperty(prefix = "ai.spring-ai.chat", name = "enabled", havingValue = "true")
    public ChatClient springAiSiliconFlowChatClient(@Qualifier("modelStreamExecutor") Executor modelStreamExecutor) {
        return new SpringAiChatClient(SpringAiProviderIds.SILICON_FLOW, modelStreamExecutor);
    }

    /**
     * 「codex」注册 Ollama Chat 适配客户端，使用独立 provider id 避免与原 Ollama 客户端冲突。
     */
    @Bean("springAiOllamaChatClient")
    @ConditionalOnProperty(prefix = "ai.spring-ai.chat", name = "enabled", havingValue = "true")
    public ChatClient springAiOllamaChatClient(@Qualifier("modelStreamExecutor") Executor modelStreamExecutor) {
        return new SpringAiChatClient(SpringAiProviderIds.OLLAMA, modelStreamExecutor);
    }

    /**
     * 「codex」注册硅基流动 Embedding 适配客户端，默认不参与路由。
     */
    @Bean("springAiSiliconFlowEmbeddingClient")
    @ConditionalOnProperty(prefix = "ai.spring-ai.embedding", name = "enabled", havingValue = "true")
    public EmbeddingClient springAiSiliconFlowEmbeddingClient() {
        return new SpringAiEmbeddingClient(SpringAiProviderIds.SILICON_FLOW);
    }

    /**
     * 「codex」注册 Ollama Embedding 适配客户端，默认不参与路由。
     */
    @Bean("springAiOllamaEmbeddingClient")
    @ConditionalOnProperty(prefix = "ai.spring-ai.embedding", name = "enabled", havingValue = "true")
    public EmbeddingClient springAiOllamaEmbeddingClient() {
        return new SpringAiEmbeddingClient(SpringAiProviderIds.OLLAMA);
    }
}
