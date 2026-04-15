package io.jbot.config;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.chat.listener.ChatModelErrorContext;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.listener.ChatModelRequestContext;
import dev.langchain4j.model.chat.listener.ChatModelResponseContext;
import dev.langchain4j.model.dashscope.QwenChatModel;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.AiServices;
import io.jbot.agent.Assistant;
import io.jbot.agent.tools.JBotTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.List;

@Configuration
public class AgentConfig {
    private static final Logger log = LoggerFactory.getLogger(AgentConfig.class);

    @Value("${llm.dashscope.api-key:}")
    private String dashscopeApiKey;

    @Value("${llm.dashscope.main-model:}")
    private String dashscopeMainModel;

    @Value("${llm.lmstudio.api-key:}")
    private String lmStudioApiKey;

    @Value("${llm.lmstudio.base-url:}")
    private String lmStudioBaseUrl;

    @Value("${llm.lmstudio.model-name:}")
    private String lmStudioModelName;

    @Value("${llm.google.gemini.api-key:}")
    private String geminiApiKey;

    @Value("${llm.google.gemini.model-name:}")
    private String geminiModelName;

    @Value("${jbot.llm.timeout:120}")
    private int llmTimeout;

    @Bean
    @ConditionalOnProperty(name = "jbot.llm.provider", havingValue = "gemini")
    public ChatLanguageModel geminiChatLanguageModel() {
        log.info("Initializing Google Gemini Model: {}, timeout: {}s", geminiModelName, llmTimeout);
        return GoogleAiGeminiChatModel.builder()
                .apiKey(geminiApiKey)
                .modelName(geminiModelName)
                .timeout(Duration.ofSeconds(llmTimeout))
                .listeners(List.of(createChatModelListener()))
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = "jbot.llm.provider", havingValue = "dashscope", matchIfMissing = true)
    public ChatLanguageModel qwenChatLanguageModel() {
        log.info("Initializing DashScope Main Model: {}, timeout: {}s", dashscopeMainModel, llmTimeout);
        return QwenChatModel.builder()
                .apiKey(dashscopeApiKey)
                .modelName(dashscopeMainModel)
//                .timeout(Duration.ofSeconds(llmTimeout))
                .listeners(List.of(createChatModelListener()))
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = "jbot.llm.provider", havingValue = "lmstudio")
    public ChatLanguageModel lmStudioChatLanguageModel() {
        log.info("Initializing lmstudio-compatible Main Model: {} (Base URL: {}), timeout: {}s", lmStudioModelName, lmStudioBaseUrl, llmTimeout);
        return OpenAiChatModel.builder()
                .apiKey(lmStudioApiKey)
                .baseUrl(lmStudioBaseUrl)
                .modelName(lmStudioModelName)
                .timeout(Duration.ofSeconds(llmTimeout))
                .listeners(List.of(createChatModelListener()))
                .build();
    }

    private ChatModelListener createChatModelListener() {
        return new ChatModelListener() {
            @Override
            public void onRequest(ChatModelRequestContext context) {
                StringBuilder sb = new StringBuilder();
                for (ChatMessage m : context.request().messages()) {
                    if (m instanceof UserMessage) {
                        sb.append("[USER]: ").append(m.text()).append("\n");
                    } else if (m instanceof AiMessage ai) {
                        if (ai.text() != null && !ai.text().isBlank()) {
                            sb.append("[AI]: ").append(ai.text()).append("\n");
                        }
                        if (ai.hasToolExecutionRequests()) {
                            for (ToolExecutionRequest req : ai.toolExecutionRequests()) {
                                sb.append("  -> [AI Tool Call]: ").append(req.name()).append("(args: ").append(req.arguments()).append(")\n");
                            }
                        }
                    }
                }
                log.info("""
                                
                                ======================== [LLM REQUEST] ========================
                                {}\
                                ===============================================================""",
                        sb
                );

                // 获取当前请求的消息列表，如果是 ReAct 循环，消息列表中会包含之前的 ToolExecutionResult
                List<ChatMessage> messages = context.request().messages();
                long toolCallCount = messages.stream()
                        .filter(m -> m instanceof ToolExecutionResultMessage)
                        .count();

                log.info("当前 ReAct 循环深度: {}", toolCallCount);

                if (toolCallCount > 10) {
                    throw new RuntimeException("ReAct 循环过深，可能陷入死循环，强制终止");
                }
            }

            @Override
            public void onResponse(ChatModelResponseContext context) {
                AiMessage aiMessage = context.response().aiMessage();
                TokenUsage tokenUsage = context.response().tokenUsage();
                StringBuilder sb = new StringBuilder();
                if (aiMessage.text() != null && !aiMessage.text().isBlank()) {
                    sb.append("AI Message: ").append(aiMessage.text()).append("\n");
                }
                if (aiMessage.hasToolExecutionRequests()) {
                    sb.append("Tool Requests:\n");
                    for (ToolExecutionRequest req : aiMessage.toolExecutionRequests()) {
                        sb.append(String.format("  - %s(args: %s)\n", req.name(), req.arguments()));
                    }
                }
                log.info("""
                                
                                ======================= [LLM RESPONSE] =======================
                                {}\
                                Token Usage: [Input: {}, Output: {}, Total: {}]
                                ===============================================================""",
                        sb,
                        tokenUsage != null ? tokenUsage.inputTokenCount() : 0,
                        tokenUsage != null ? tokenUsage.outputTokenCount() : 0,
                        tokenUsage != null ? tokenUsage.totalTokenCount() : 0
                );
            }

            @Override
            public void onError(ChatModelErrorContext context) {
                log.error("\n========================= [LLM ERROR] =========================\n" +
                                "Error: {}\n" +
                                "===============================================================",
                        context.error().getMessage(), context.error());
            }
        };
    }

    @Bean
    public ChatMemoryProvider chatMemoryProvider(io.jbot.agent.MemoryService memoryService) {
        return memoryId -> MessageWindowChatMemory.builder()
                .maxMessages(100)
                .id(memoryId)
                .chatMemoryStore(memoryService)
                .build();
    }

    @Bean
    public Assistant assistant(
            ChatLanguageModel chatLanguageModel,
            ChatMemoryProvider chatMemoryProvider,
            List<JBotTool> tools
    ) {
        log.info("Creating Assistant with tools: {}", tools.stream()
                .map(t -> t.getClass().getSimpleName().split("\\$\\$")[0])
                .toList());

        return AiServices.builder(Assistant.class)
                .chatLanguageModel(chatLanguageModel)
//                .toolProvider(new ToolProvider() {
//                    @Override
//                    public ToolProviderResult provideTools(ToolProviderRequest toolProviderRequest) {
//                        return ToolProviderResult.builder().add(ToolSpecification.builder().build(), ).build();
//                    }
//                })
                .chatMemoryProvider(chatMemoryProvider)
                .tools(tools.toArray())
                .build();
    }
}
