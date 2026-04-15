package io.jbot.agent.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.Tool;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 网页工具集。使用 Tavily API 提供高质量搜索和网页内容抓取。
 * Free 1,000 API Credits (Monthly)
 * url : https://app.tavily.com/billing
 * 跟skill重复了，所以弃用
 */
@Component
@ConditionalOnProperty(prefix = "jbot.tools.tavily", name = "enabled", havingValue = "true", matchIfMissing = false)
public class TavilySearchTool implements JBotTool {
    private static final Logger log = LoggerFactory.getLogger(TavilySearchTool.class);

    @Value("${jbot.tools.web.search.api-key:}")
    private String tavilyApiKey;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final OkHttpClient httpClient = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build();

    @Tool("在互联网上搜索信息。返回标题、URL 和摘要。")
    public String webSearch(String query, Integer count) {
        if (tavilyApiKey == null || tavilyApiKey.isEmpty()) {
            String error = "Error: Tavily API key not configured. Set TAVILY_API_KEY environment variable.";
            log.info("【工具结果】webSearch: {}", error);
            return error;
        }

        int n = (count != null) ? Math.min(Math.max(count, 1), 10) : 5;
        log.info("【工具调用】Searching the web for: [{}], count: {}", query, n);

        try {
            Map<String, Object> bodyMap = Map.of(
                    "query", query,
                    "max_results", n,
                    "search_depth", "advanced"
            );
            String jsonBody = objectMapper.writeValueAsString(bodyMap);

            Request request = new Request.Builder()
                    .url("https://api.tavily.com/search")
                    .post(RequestBody.create(jsonBody, MediaType.get("application/json")))
                    .addHeader("Authorization", "Bearer " + tavilyApiKey)
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    String error = "Error: Tavily Search API returned HTTP " + response.code();
                    log.info("【工具结果】webSearch: {}", error);
                    return error;
                }
                String result = response.body().string();
                log.info("【工具结果】webSearch (len: {}): {}", result.length(), result.length() > 500 ? result.substring(0, 500) + "..." : result);
                return result;
            }
        } catch (Exception e) {
            log.error("Web search failed", e);
            String error = "Error: " + e.getMessage();
            log.info("【工具结果】webSearch: {}", error);
            return error;
        }
    }

    @Tool("获取指定 URL 的网页内容，并提取为干净的 Markdown 文本。")
    public String webFetch(String url) {
        if (tavilyApiKey == null || tavilyApiKey.isEmpty()) {
            String error = "Error: Tavily API key not configured. Set TAVILY_API_KEY environment variable.";
            log.info("【工具结果】webFetch: {}", error);
            return error;
        }

        log.info("【工具调用】Fetching and extracting content from URL: {}", url);

        try {
            Map<String, Object> bodyMap = Map.of(
                    "urls", List.of(url)
            );
            String jsonBody = objectMapper.writeValueAsString(bodyMap);

            Request request = new Request.Builder()
                    .url("https://api.tavily.com/extract")
                    .post(RequestBody.create(jsonBody, MediaType.get("application/json")))
                    .addHeader("Authorization", "Bearer " + tavilyApiKey)
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    String error = "Error: HTTP " + response.code() + " when extracting from " + url;
                    log.info("【工具结果】webFetch: {}", error);
                    return error;
                }
                String result = response.body().string();
                log.info("【工具结果】webFetch (len: {}): {}", result.length(), result.length() > 500 ? result.substring(0, 500) + "..." : result);
                return result;
            }
        } catch (Exception e) {
            log.error("Web fetch (extract) failed", e);
            String error = "Error: " + e.getMessage();
            log.info("【工具结果】webFetch: {}", error);
            return error;
        }
    }
}
