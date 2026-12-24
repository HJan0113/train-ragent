package com.nageoffer.ai.ragent.rag.rewrite;

import com.nageoffer.ai.ragent.rag.core.rewrite.QueryRewriteService;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@RequiredArgsConstructor(onConstructor = @__(@Autowired))
public class QueryRewriteTests {

    private final QueryRewriteService queryRewriteService;

    @ParameterizedTest(name = "查询改写 {index}：{0}")
    @ValueSource(strings = {
            "请帮我查一下 Linux 服务与日志排查实验的指导书",
            "你底层用的什么模型？",
            "Docker 实验中宿主机的端口是多少？容器启动失败要看哪些日志？",
            "数据库建模和 SQL 实验分别要提交什么材料？",
            "云端实训环境里的 JDK 是哪个版本？"
    })
    void testQueryRewrite(String question) {
        assertThat(queryRewriteService.rewrite(question)).isNotBlank();
    }
}
