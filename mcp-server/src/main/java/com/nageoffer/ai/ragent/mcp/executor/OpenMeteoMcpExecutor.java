package com.nageoffer.ai.ragent.mcp.executor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.JsonSchema;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class OpenMeteoMcpExecutor {

    private static final String TOOL_ID = "weather_realtime_query";
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final Map<String, double[]> CITY_COORDINATES = Map.of(
            "北京", new double[]{39.9042, 116.4074},
            "上海", new double[]{31.2304, 121.4737},
            "杭州", new double[]{30.2741, 120.1551},
            "广州", new double[]{23.1291, 113.2644},
            "深圳", new double[]{22.5431, 114.0579}
    );

    @Bean
    public McpServerFeatures.SyncToolSpecification openMeteoToolSpecification() {
        return new McpServerFeatures.SyncToolSpecification(buildTool(), (exchange, request) -> handleCall(request));
    }

    private Tool buildTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("city", Map.of("type", "string", "description", "城市名称，如北京、上海、杭州、广州、深圳"));

        JsonSchema schema = new JsonSchema("object", properties, List.of("city"), null, null, null);

        return Tool.builder()
                .name(TOOL_ID)
                .description("查询指定城市的实时天气，包括温度、体感温度、湿度、风速等")
                .inputSchema(schema)
                .build();
    }

    private CallToolResult handleCall(CallToolRequest request) {
        try {
            String city = String.valueOf(request.arguments().get("city"));
            double[] point = CITY_COORDINATES.get(city);
            if (point == null) {
                return error("暂不支持该城市，当前支持：" + String.join("、", CITY_COORDINATES.keySet()));
            }

            String url = "https://api.open-meteo.com/v1/forecast"
                    + "?latitude=" + point[0]
                    + "&longitude=" + point[1]
                    + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,wind_speed_10m"
                    + "&timezone=Asia%2FShanghai";

            HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(url)).GET().build();
            String body = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString()).body();
            JsonNode current = objectMapper.readTree(body).get("current");

            String result = """
                    
                    温度：%s°C
                    体感温度：%s°C
                    湿度：%s%%
                    风速：%s km/h
                    """.formatted(
                    city,
                    current.get("temperature_2m").asText(),
                    current.get("apparent_temperature").asText(),
                    current.get("relative_humidity_2m").asText(),
                    current.get("wind_speed_10m").asText()
            );

            return success(result);
        } catch (Exception e) {
            return error("天气查询失败：" + e.getMessage());
        }
    }

    private CallToolResult success(String text) {
        return CallToolResult.builder().content(List.of(new TextContent(text))).isError(false).build();
    }

    private CallToolResult error(String text) {
        return CallToolResult.builder().content(List.of(new TextContent(text))).isError(true).build();
    }
}
