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
 */package com.nageoffer.ai.ragent.infra.springai.embedding;

import com.nageoffer.ai.ragent.framework.errorcode.BaseErrorCode;
import com.nageoffer.ai.ragent.framework.exception.RemoteException;
import com.nageoffer.ai.ragent.infra.config.AIModelProperties;
import com.nageoffer.ai.ragent.infra.embedding.EmbeddingClient;
import com.nageoffer.ai.ragent.infra.model.ModelTarget;
import com.nageoffer.ai.ragent.infra.springai.SpringAiProviderIds;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 「codex」将项目现有 EmbeddingClient 契约适配到 Spring AI EmbeddingModel。
 */
public class SpringAiEmbeddingClient implements EmbeddingClient {

    private static final String CHAT_ENDPOINT = "chat";
    private static final String EMBEDDING_ENDPOINT = "embedding";
    private static final String DEFAULT_COMPATIBLE_CHAT_PATH = "/v1/chat/completions";
    private static final String DEFAULT_COMPATIBLE_EMBEDDING_PATH = "/v1/embeddings";
    private static final String DEFAULT_OLLAMA_BASE_URL = "http://localhost:11434";

    private final String providerId;

    /**
     * 「codex」创建指定 provider id 的 Spring AI Embedding 适配客户端。
     */
    public SpringAiEmbeddingClient(String providerId) {
        this.providerId = providerId;
    }

    /**
     * 「codex」返回用于接入现有 ModelTarget 路由表的 provider id。
     */
    @Override
    public String provider() {
        return providerId;
    }

    /**
     * 「codex」对单条文本调用 Spring AI EmbeddingModel，并返回项目现有 List<Float> 格式。
     */
    @Override
    public List<Float> embed(String text, ModelTarget target) {
        List<List<Float>> rows = embedBatch(List.of(text), target);
        return rows.get(0);
    }

    /**
     * 「codex」批量调用 Spring AI EmbeddingModel，并严格校验候选模型配置中的向量维度。
     */
    @Override
    public List<List<Float>> embedBatch(List<String> texts, ModelTarget target) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        EmbeddingModel model = createModel(target);
        EmbeddingResponse response = model.call(new EmbeddingRequest(texts, embeddingOptions(target)));
        List<Embedding> results = response == null ? List.of() : response.getResults();
        if (results.size() != texts.size()) {
            throw new RemoteException(
                    "Spring AI Embedding result size mismatch: expected=" + texts.size()
                            + ", actual=" + results.size()
                            + ", model=" + requireModel(target),
                    BaseErrorCode.REMOTE_ERROR);
        }
        List<List<Float>> vectors = new ArrayList<>(results.size());
        for (Embedding result : results) {
            vectors.add(toFloatList(result.getOutput(), target));
        }
        return vectors;
    }

    private EmbeddingModel createModel(ModelTarget target) {
        if (SpringAiProviderIds.OLLAMA.equals(providerId)) {
            return createOllamaModel(target);
        }
        if (SpringAiProviderIds.SILICON_FLOW.equals(providerId)) {
            return createOpenAiCompatibleModel(target);
        }
        throw new RemoteException("Unsupported Spring AI embedding provider: " + providerId, BaseErrorCode.REMOTE_ERROR);
    }

    private EmbeddingModel createOpenAiCompatibleModel(ModelTarget target) {
        AIModelProperties.ProviderConfig provider = requireProvider(target);
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(requireBaseUrl(provider))
                .apiKey(requireApiKey(provider))
                .completionsPath(resolveEndpoint(provider, CHAT_ENDPOINT, DEFAULT_COMPATIBLE_CHAT_PATH))
                .embeddingsPath(resolveEndpoint(provider, EMBEDDING_ENDPOINT, DEFAULT_COMPATIBLE_EMBEDDING_PATH))
                .build();
        return new OpenAiEmbeddingModel(
                api,
                MetadataMode.EMBED,
                openAiOptions(target),
                RetryUtils.DEFAULT_RETRY_TEMPLATE);
    }

    private EmbeddingModel createOllamaModel(ModelTarget target) {
        AIModelProperties.ProviderConfig provider = requireProvider(target);
        OllamaApi api = OllamaApi.builder()
                .baseUrl(resolveBaseUrl(provider, DEFAULT_OLLAMA_BASE_URL))
                .build();
        return OllamaEmbeddingModel.builder()
                .ollamaApi(api)
                .defaultOptions(ollamaOptions(target))
                .build();
    }

    private org.springframework.ai.embedding.EmbeddingOptions embeddingOptions(ModelTarget target) {
        return SpringAiProviderIds.OLLAMA.equals(providerId) ? ollamaOptions(target) : openAiOptions(target);
    }

    private OpenAiEmbeddingOptions openAiOptions(ModelTarget target) {
        OpenAiEmbeddingOptions.Builder builder = OpenAiEmbeddingOptions.builder()
                .model(requireModel(target))
                .encodingFormat("float");
        if (target.candidate().getDimension() != null) {
            builder.dimensions(target.candidate().getDimension());
        }
        return builder.build();
    }

    private OllamaEmbeddingOptions ollamaOptions(ModelTarget target) {
        OllamaEmbeddingOptions.Builder builder = OllamaEmbeddingOptions.builder()
                .model(requireModel(target));
        if (target.candidate().getDimension() != null) {
            builder.dimensions(target.candidate().getDimension());
        }
        return builder.build();
    }

    private List<Float> toFloatList(float[] output, ModelTarget target) {
        if (output == null) {
            throw new RemoteException(
                    "Spring AI Embedding output missing: model=" + requireModel(target),
                    BaseErrorCode.REMOTE_ERROR);
        }
        Integer expected = target.candidate().getDimension();
        if (expected != null && output.length != expected) {
            throw new RemoteException(
                    "Spring AI Embedding dimension mismatch: expected=" + expected
                            + ", actual=" + output.length
                            + ", model=" + requireModel(target),
                    BaseErrorCode.REMOTE_ERROR);
        }
        List<Float> vector = new ArrayList<>(output.length);
        for (float value : output) {
            vector.add(value);
        }
        return vector;
    }

    private AIModelProperties.ProviderConfig requireProvider(ModelTarget target) {
        if (target == null || target.provider() == null) {
            throw new RemoteException("Spring AI provider config missing: " + providerId, BaseErrorCode.REMOTE_ERROR);
        }
        return target.provider();
    }

    private String requireModel(ModelTarget target) {
        if (target == null || target.candidate() == null || !StringUtils.hasText(target.candidate().getModel())) {
            throw new RemoteException("Spring AI embedding model missing: " + providerId, BaseErrorCode.REMOTE_ERROR);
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
