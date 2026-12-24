package com.nageoffer.ai.ragent.rag.Intent;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.nageoffer.ai.ragent.infra.chat.LLMService;
import com.nageoffer.ai.ragent.framework.convention.ChatMessage;
import com.nageoffer.ai.ragent.framework.convention.ChatRequest;
import com.nageoffer.ai.ragent.infra.util.LLMResponseCleaner;
import com.nageoffer.ai.ragent.rag.constant.RAGConstant;
import com.nageoffer.ai.ragent.rag.core.prompt.PromptTemplateLoader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Slf4j
@SpringBootTest
@RequiredArgsConstructor(onConstructor = @__(@Autowired))
public class SimpleIntentClassifierTests {

    private final LLMService llmService;
    private final PromptTemplateLoader templateLoader;

    private final Gson gson = new Gson();

    @Test
    public void intentClassifier() {
        String question = "我的云端实训环境一直显示启动中，应该怎么办？";
        String categories = Arrays.stream(Category.values())
                .map(category -> "- id=" + category.name() + "\n  description=" + category.description)
                .collect(Collectors.joining("\n"));
        String prompt = templateLoader.render(RAGConstant.INTENT_CLASSIFIER_PROMPT_PATH,
                Map.of("intent_list", categories));
        ChatRequest request = ChatRequest.builder()
                .messages(List.of(ChatMessage.system(prompt), ChatMessage.user(question)))
                .thinking(false)
                .build();
        String response = LLMResponseCleaner.stripMarkdownCodeFence(llmService.chat(request));
        JsonArray result = gson.fromJson(response, JsonArray.class);
        assertEquals("ENVIRONMENT", result.get(0).getAsJsonObject().get("id").getAsString());
    }

    @Test
    public void multiExpertIntentClassifier() {
        String question = "实验报告晚交一天会扣多少分？";
        List<Category> categories = List.of(Category.values());

        ExecutorService executor = Executors.newFixedThreadPool(categories.size());

        List<CompletableFuture<CategoryScore>> futures = categories.stream()
                .map(cat -> CompletableFuture.supplyAsync(
                        () -> scoreCategory(cat, question),
                        executor))
                .toList();

        List<CategoryScore> scores = futures.stream()
                .map(CompletableFuture::join)
                .toList();

        executor.shutdown();

        CategoryScore best = scores.stream()
                .max(Comparator.comparingDouble(CategoryScore::score))
                .orElseThrow();

        assertEquals(Category.GRADING, best.category());
    }

    private CategoryScore scoreCategory(Category category, String question) {
        String prompt = buildCategoryScorePrompt(category, question);

        String resp = LLMResponseCleaner.stripMarkdownCodeFence(llmService.chat(prompt));
        try {
            JsonObject obj = gson.fromJson(resp, JsonObject.class);
            double score = obj.get("score").getAsDouble();
            String reason = obj.has("reason") && !obj.get("reason").isJsonNull()
                    ? obj.get("reason").getAsString()
                    : "";
            return new CategoryScore(category, score, reason, resp);
        } catch (Exception e) {
            log.warn("parse category score failed, category={}, resp={}", category.name(), resp, e);
            // 解析失败当 0 分
            return new CategoryScore(category, 0.0, "parse_failed", resp);
        }
    }

    private String buildCategoryScorePrompt(Category category, String question) {
        String joinedExamples = category.examples.stream()
                .map(ex -> "- " + ex)
                .collect(Collectors.joining("\n"));

        return """
                你是一个高校实训知识库 RAG 系统中的【意图评分模块】。
                现在你只负责判断：当前这个“用户问题”，和下面这个【单一分类】是否属于同一类问题。
                
                请根据分类的说明和典型问题示例，判断该用户问题与该分类的相关度，并打一个 0~1 的分数。
                
                评分说明：
                - 0.0：完全无关
                - 0.3：略有关系，但大概率不是这个分类
                - 0.6：有一定关系，可以考虑作为候选
                - 0.8~1.0：高度相关，几乎可以认为就是这个分类的问题
                
                请注意：
                - 需要支持模糊问法和同义表达（例如“评分办法”“怎么给分”“扣多少分”，都归入评分规则类）。
                - 不需要和其他分类比较，只评估「当前分类 vs 当前问题」这一对的相关度。
                
                【当前分类】
                编码：%s
                说明：%s
                
                【该分类的典型问题示例（仅示例，并不完整）】
                %s
                
                【用户问题】
                %s
                
                【输出格式要求】：
                1. 只输出一个 JSON对象，不要包含任何多余文字。
                2. 必须包含字段：
                   - score: 0~1 的小数，例如 0.85
                   - reason: 简要中文说明你打这个分的原因
                
                示例输出：
                {
                  "score": 0.93,
                  "reason": "问题询问如何构建镜像，与实验操作步骤高度相关"
                }
                """
                .formatted(
                        category.name(),
                        category.description,
                        joinedExamples,
                        question
                );
    }

    private enum Category {
        GUIDE("实验步骤、命令和操作方法", List.of("如何构建 Docker 镜像？", "怎样查看 Linux 服务日志？")),
        GRADING("评分标准、扣分规则和过程评价", List.of("迟交报告如何计分？", "过程分占多少？")),
        SUBMISSION("提交材料、格式和截止时间", List.of("报告要附哪些截图？", "作业什么时候截止？")),
        ENVIRONMENT("云端实训环境的启动、连接和故障处理", List.of("怎么进入云端终端？", "实训环境无法启动怎么办？")),
        GENERAL("其他问题", List.of("你可以提供哪些帮助？"));

        private final String description;
        private final List<String> examples;

        Category(String description, List<String> examples) {
            this.description = description;
            this.examples = examples;
        }
    }

    /**
     * 单个分类打分结果
     */
    private record CategoryScore(
            Category category,
            double score,
            String reason,
            String rawResp
    ) {
    }
}
