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
 */package com.nageoffer.ai.ragent.infra.springai.chat;

import com.nageoffer.ai.ragent.framework.convention.ChatMessage;
import com.nageoffer.ai.ragent.framework.convention.ChatRequest;
import com.nageoffer.ai.ragent.framework.errorcode.BaseErrorCode;
import com.nageoffer.ai.ragent.framework.exception.RemoteException;
import com.nageoffer.ai.ragent.framework.trace.RagTraceNode;
import com.nageoffer.ai.ragent.infra.chat.StreamCallback;
import com.nageoffer.ai.ragent.infra.chat.StreamCancellationHandle;
import com.nageoffer.ai.ragent.infra.config.AIModelProperties;
import com.nageoffer.ai.ragent.infra.model.ModelTarget;
import com.nageoffer.ai.ragent.infra.springai.SpringAiProviderIds;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.util.StringUtils;
import reactor.core.Disposable;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 「codex」将项目现有 ChatClient 适配到 Spring AI 官方 ChatClient，业务层仍通过 RoutingLLMService 调用。
 */
public class SpringAiChatClient implements com.nageoffer.ai.ragent.infra.chat.ChatClient {

    private static final String CHAT_ENDPOINT = "chat";
    private static final String EMBEDDING_ENDPOINT = "embedding";
    private static final String DEFAULT_COMPATIBLE_CHAT_PATH = "/v1/chat/completions";
    private static final String DEFAULT_COMPATIBLE_EMBEDDING_PATH = "/v1/embeddings";
    private static final String DEFAULT_OLLAMA_BASE_URL = "http://localhost:11434";

    private final String providerId;
    private final Executor modelStreamExecutor;

    /**
     * 「codex」创建指定 provider id 的 Spring AI Chat 适配客户端。
     */
    public SpringAiChatClient(String providerId, Executor modelStreamExecutor) {
        this.providerId = providerId;
        this.modelStreamExecutor = modelStreamExecutor;
    }

    /**
     * 「codex」返回用于接入现有 ModelTarget 路由表的 provider id。
     */
    @Override
    public String provider() {
        return providerId;
    }

    /**
     * 「codex」同步调用 Spring AI 官方 ChatClient，并转换为项目原有字符串响应。
     */
    @Override
    @RagTraceNode(name = "spring-chat", type = "LLM_PROVIDER")
    public String chat(ChatRequest request, ModelTarget target) {
        ChatClient chatClient = ChatClient.create(createModel(target, request));
        String content = chatClient
                .prompt(toPrompt(request, target))
                .call()
                .content();
        return content == null ? "" : content;
    }

    /**
     * 「codex」流式调用 Spring AI 官方 ChatClient，并桥接回现有 StreamCallback；Spring AI reasoning 元数据暂不稳定输出到 onThinking。
     */
    @Override
    @RagTraceNode(name = "spring-stream-chat", type = "LLM_PROVIDER")
    public StreamCancellationHandle streamChat(
            ChatRequest request,
            StreamCallback callback,
            ModelTarget target) {
        ChatClient chatClient = ChatClient.create(createModel(target, request));
        AtomicBoolean cancelled = new AtomicBoolean(false);
        Disposable disposable = chatClient.prompt(toPrompt(request, target))
                .stream()
                .content()
                .subscribeOn(Schedulers.fromExecutor(modelStreamExecutor))
                .subscribe(
                        response -> emitContent(response, callback, cancelled),
                        error -> {
                            if (!cancelled.get()) {
                                callback.onError(error);
                            }
                        },
                        () -> {
                            if (!cancelled.get()) {
                                callback.onComplete();
                            }
                        });
        return () -> {
            cancelled.set(true);
            disposable.dispose();
        };
    }


    private ChatModel createModel(ModelTarget target, ChatRequest request) {
        if (SpringAiProviderIds.OLLAMA.equals(providerId)) {
            return createOllamaModel(target, request);
        }
        if (SpringAiProviderIds.BAI_LIAN.equals(providerId) || SpringAiProviderIds.SILICON_FLOW.equals(providerId)) {
            return createOpenAiCompatibleModel(target, request);
        }
        throw new RemoteException("Unsupported Spring AI chat provider: " + providerId, BaseErrorCode.REMOTE_ERROR);
    }

    private ChatModel createOpenAiCompatibleModel(
            ModelTarget target,
            ChatRequest request) {
        AIModelProperties.ProviderConfig provider = requireProvider(target);
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(requireBaseUrl(provider))
                .apiKey(requireApiKey(provider))
                .completionsPath(resolveEndpoint(provider, CHAT_ENDPOINT, DEFAULT_COMPATIBLE_CHAT_PATH))
                .embeddingsPath(resolveEndpoint(provider, EMBEDDING_ENDPOINT, DEFAULT_COMPATIBLE_EMBEDDING_PATH))
                .build();
        return OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(openAiOptions(target, request))
                .build();
    }

    private ChatModel createOllamaModel(ModelTarget target, ChatRequest request) {
        AIModelProperties.ProviderConfig provider = requireProvider(target);
        OllamaApi api = OllamaApi.builder()
                .baseUrl(resolveBaseUrl(provider, DEFAULT_OLLAMA_BASE_URL))
                .build();
        return OllamaChatModel.builder()
                .ollamaApi(api)
                .defaultOptions(ollamaOptions(target, request))
                .build();
    }

    private OpenAiChatOptions openAiOptions(
            ModelTarget target,
            ChatRequest request) {
        OpenAiChatOptions.Builder builder = OpenAiChatOptions.builder()
                .model(requireModel(target));
        if (request.getTemperature() != null) {
            builder.temperature(request.getTemperature());
        }
        if (request.getTopP() != null) {
            builder.topP(request.getTopP());
        }
        if (request.getMaxTokens() != null) {
            builder.maxTokens(request.getMaxTokens());
        }
        if (request.getTopK() != null) {
            Map<String, Object> extraBody = new HashMap<>();
            extraBody.put("top_k", request.getTopK());
            builder.extraBody(extraBody);
        }
        return builder.build();
    }

    private OllamaChatOptions ollamaOptions(
            ModelTarget target,
            ChatRequest request) {
        OllamaChatOptions.Builder builder = OllamaChatOptions.builder()
                .model(requireModel(target));
        if (request.getTemperature() != null) {
            builder.temperature(request.getTemperature());
        }
        if (request.getTopP() != null) {
            builder.topP(request.getTopP());
        }
        if (request.getTopK() != null) {
            builder.topK(request.getTopK());
        }
        if (request.getMaxTokens() != null) {
            builder.numPredict(request.getMaxTokens());
        }
        if (Boolean.TRUE.equals(request.getThinking())) {
            builder.enableThinking();
        } else if (Boolean.FALSE.equals(request.getThinking())) {
            builder.disableThinking();
        }
        return builder.build();
    }

    private Prompt toPrompt(ChatRequest request, ModelTarget target) {
        List<Message> messages = new ArrayList<>();
        if (request.getMessages() != null) {
            for (ChatMessage chatMessage : request.getMessages()) {
                if (chatMessage == null || !StringUtils.hasText(chatMessage.getContent())) {
                    continue;
                }
                messages.add(
                        switch (chatMessage.getRole()) {
                            case SYSTEM -> new SystemMessage(chatMessage.getContent());
                            case ASSISTANT -> new AssistantMessage(chatMessage.getContent());
                            case USER -> new UserMessage(chatMessage.getContent());
                        }
                );
            }
        }
        ChatOptions options = SpringAiProviderIds.OLLAMA.equals(providerId)
                ? ollamaOptions(target, request)
                : openAiOptions(target, request);
        return new Prompt(messages, options);
    }

    private void emitContent(String content, StreamCallback callback, AtomicBoolean cancelled) {
        if (cancelled.get()) {
            return;
        }
        if (StringUtils.hasText(content)) {
            callback.onContent(content);
        }
    }

    private AIModelProperties.ProviderConfig requireProvider(
            ModelTarget target) {
        if (target == null || target.provider() == null) {
            throw new RemoteException("Spring AI provider config missing: " + providerId, BaseErrorCode.REMOTE_ERROR);
        }
        return target.provider();
    }

    private String requireModel(ModelTarget target) {
        if (target == null || target.candidate() == null || !StringUtils.hasText(target.candidate().getModel())) {
            throw new RemoteException("Spring AI chat model missing: " + providerId, BaseErrorCode.REMOTE_ERROR);
        }
        return target.candidate().getModel();
    }

    private String requireBaseUrl(AIModelProperties.ProviderConfig provider) {
        if (!StringUtils.hasText(provider.getUrl())) {
            throw new RemoteException("Spring AI provider url missing: " + providerId, BaseErrorCode.REMOTE_ERROR);
        }
        return provider.getUrl();
    }

    private String requireApiKey(AIModelProperties.ProviderConfig provider) {
        if (!StringUtils.hasText(provider.getApiKey())) {
            throw new RemoteException("Spring AI provider api key missing: " + providerId, BaseErrorCode.REMOTE_ERROR);
        }
        return provider.getApiKey();
    }

    private String resolveBaseUrl(AIModelProperties.ProviderConfig provider, String defaultUrl) {
        return StringUtils.hasText(provider.getUrl()) ? provider.getUrl() : defaultUrl;
    }

    private String resolveEndpoint(AIModelProperties.ProviderConfig provider, String key, String defaultPath) {
        Map<String, String> endpoints = provider.getEndpoints();
        if (endpoints == null) {
            return defaultPath;
        }
        return StringUtils.hasText(endpoints.get(key)) ? endpoints.get(key) : defaultPath;
    }
}
