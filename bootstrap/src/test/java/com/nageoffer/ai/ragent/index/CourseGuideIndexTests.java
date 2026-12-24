package com.nageoffer.ai.ragent.index;

import com.nageoffer.ai.ragent.core.chunk.ChunkEmbeddingService;
import com.nageoffer.ai.ragent.core.chunk.ChunkingMode;
import com.nageoffer.ai.ragent.core.chunk.VectorChunk;
import com.nageoffer.ai.ragent.core.chunk.strategy.StructureAwareTextChunker;
import com.nageoffer.ai.ragent.framework.convention.RetrievedChunk;
import com.nageoffer.ai.ragent.infra.chat.LLMService;
import com.nageoffer.ai.ragent.rag.config.RAGDefaultProperties;
import com.nageoffer.ai.ragent.rag.core.prompt.PromptContext;
import com.nageoffer.ai.ragent.rag.core.prompt.PromptTemplateLoader;
import com.nageoffer.ai.ragent.rag.core.prompt.RAGPromptService;
import com.nageoffer.ai.ragent.rag.core.retrieve.RetrieveRequest;
import com.nageoffer.ai.ragent.rag.core.retrieve.RetrieverService;
import com.nageoffer.ai.ragent.rag.core.vector.VectorStoreService;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.DefaultResourceLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class CourseGuideIndexTests {

    private List<VectorChunk> splitGuide() throws IOException {
        Path guide = Path.of("../resources/docs/knowledge/train/guides/实验指导-Docker部署Java程序.md");
        return new StructureAwareTextChunker().chunk(Files.readString(guide),
                ChunkingMode.STRUCTURE_AWARE.createOptions(Map.of()));
    }

    @Test
    void keepsPortMappingInOneChunk() throws IOException {
        assertThat(splitGuide()).extracting(VectorChunk::getContent)
                .anySatisfy(text -> assertThat(text).contains("应用内部端口", "8080", "宿主机访问端口", "18080"));
    }

    @Test
    void usesTrainingPromptsForCourseAndToolResults() {
        RAGPromptService prompts = new RAGPromptService(new PromptTemplateLoader(new DefaultResourceLoader()));
        for (PromptContext context : List.of(
                PromptContext.builder().kbContext("实验指导书").build(),
                PromptContext.builder().mcpContext("工具结果").build(),
                PromptContext.builder().kbContext("实验指导书").mcpContext("工具结果").build())) {
            assertThat(prompts.buildSystemPrompt(context)).contains("高校实训平台");
        }
    }

    @Nested
    @SpringBootTest
    class GuideRetrieval {

        @Test
        void answersFromIndexedGuide(@Autowired ChunkEmbeddingService embeddings,
                                     @Autowired VectorStoreService store,
                                     @Autowired RetrieverService retriever,
                                     @Autowired RAGDefaultProperties defaults,
                                     @Autowired LLMService llm) throws IOException {
            List<VectorChunk> chunks = splitGuide();
            embeddings.embed(chunks, null);
            String collection = defaults.getCollectionName();
            String docId = UUID.randomUUID().toString();
            String question = "Docker 部署 Java 程序实验中，宿主机访问端口和应用内部端口分别是多少？";
            try {
                store.indexDocumentChunks(collection, docId, chunks);
                List<RetrievedChunk> results = retriever.retrieve(RetrieveRequest.builder()
                        .collectionName(collection).query(question).topK(5).build());
                String context = results.stream().map(RetrievedChunk::getText).collect(Collectors.joining("\n"));
                assertThat(context).contains("18080");
                String answer = llm.chat("仅根据实验指导书回答下列问题。\n" + context + "\n" + question);
                assertThat(answer).containsPattern("(?<![0-9])8080(?![0-9])").contains("18080");
            } finally {
                store.deleteDocumentVectors(collection, docId);
            }
        }
    }
}
