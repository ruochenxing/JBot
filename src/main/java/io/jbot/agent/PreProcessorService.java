package io.jbot.agent;

import com.alibaba.dashscope.aigc.multimodalconversation.MultiModalConversation;
import com.alibaba.dashscope.aigc.multimodalconversation.MultiModalConversationParam;
import com.alibaba.dashscope.aigc.multimodalconversation.MultiModalConversationResult;
import com.alibaba.dashscope.common.MultiModalMessage;
import com.alibaba.dashscope.common.Role;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.output.Response;
import io.jbot.agent.tools.McpBridgeTool;
import io.micrometer.common.util.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Map;

/**
 * 预处理器：将图片、语音、文档等非文本内容预先转化为文本描述。
 */
@Service
public class PreProcessorService {
    private static final Logger log = LoggerFactory.getLogger(PreProcessorService.class);

    @Value("${llm.dashscope.api-key:}")
    private String apiKey;

    @Value("${llm.dashscope.vision-model:}")
    private String visionModel;

    @Value("${llm.dashscope.audio-model:qwen-audio-turbo}")
    private String audioModel;

    @Value("${jbot.llm.provider:}")
    private String llmProvider;
    @Value("${llm.lmstudio.support-vision:}")
    private boolean lmstudioSupportVision;

    private final ChatLanguageModel chatLanguageModel;
    private final McpBridgeTool mcpBridgeTool;

    @Autowired
    public PreProcessorService(@Lazy ChatLanguageModel chatLanguageModel, @Lazy McpBridgeTool mcpBridgeTool) {
        this.chatLanguageModel = chatLanguageModel;
        this.mcpBridgeTool = mcpBridgeTool;
    }

    /**
     * 视觉处理：使用视觉模型生成图片/视频的文本描述
     */
    public String describeImage(byte[] rawData, String text) {
        if (rawData == null) return "[图片数据为空]";
        
        log.info("Preprocessing image using provider: {}", llmProvider);
        
        if (StringUtils.isBlank(text)) {
            text = "请简洁准确地描述这张图片的内容，以便于一个纯文本 AI 助手理解。";
        }
        
        // 如果是 Gemini、OpenAI 或 LM Studio (支持视觉且配置了 LangChain4j 模型)
        if (("gemini".equalsIgnoreCase(llmProvider) || ("lmstudio".equalsIgnoreCase(llmProvider) && lmstudioSupportVision))) {
            try {
                log.info("Attempting to describe image using ChatLanguageModel (Vision compatible)...");
                String base64Image = Base64.getEncoder().encodeToString(rawData);
                UserMessage userMessage = UserMessage.from(
                        TextContent.from(text),
                        ImageContent.from(base64Image, "image/png")
                );
                Response<AiMessage> response = chatLanguageModel.generate(userMessage);
                return response.content().text();
            } catch (Exception e) {
                log.error("Failed to describe image using ChatLanguageModel", e);
                return "[图片内容提取失败: " + e.getMessage() + "]";
            }
        }
        // 如果是 DashScope 提供者，优先使用 DashScope SDK (支持视频、音频等更多模态)
        if ("dashscope".equalsIgnoreCase(llmProvider) && StringUtils.isNotBlank(visionModel)) {
            return describeImageWithDashScope(rawData, text);
        }
        return "[图片内容提取失败: 没有找到支持的模型]";
    }

    private String describeImageWithDashScope(byte[] rawData, String text) {
        log.info("Using DashScope SDK for image description (model: {})...", visionModel);
        MultiModalConversation conv = new MultiModalConversation();
        String base64Image = Base64.getEncoder().encodeToString(rawData);
        String dataUrl = "data:image/png;base64," + base64Image;

        MultiModalMessage userMessage = MultiModalMessage.builder()
                .role(Role.USER.getValue())
                .content(Arrays.asList(
                        Collections.singletonMap("image", dataUrl),
                        Collections.singletonMap("text", text)
                )).build();

        MultiModalConversationParam param = MultiModalConversationParam.builder()
                .apiKey(apiKey)
                .model(visionModel)
                .messages(Collections.singletonList(userMessage))
                .build();

        try {
            MultiModalConversationResult result = conv.call(param);
            Map<String, Object> content = (Map<String, Object>) result.getOutput().getChoices().getFirst().getMessage().getContent().getFirst();
            return (String) content.get("text");
        } catch (Exception e) {
            log.error("DashScope image description failed", e);
            return "[DashScope 图片内容提取失败]";
        }
    }

    /**
     * 音频处理：语音转文本 (ASR)。使用 DashScope 多模态音频模型处理。
     */
    public String transcribeAudio(byte[] rawData) {
        if (rawData == null || rawData.length == 0) return "[音频数据为空]";
        
        if (!"dashscope".equalsIgnoreCase(llmProvider)) {
            return "[当前 LLM Provider 暂未实现音频 ASR 处理]";
        }

        log.info("Preprocessing audio using DashScope API (model: {})...", audioModel);
        
        try {
            MultiModalConversation conv = new MultiModalConversation();
            String base64Audio = Base64.getEncoder().encodeToString(rawData);
            // 绝大多数飞书音频通过此 Data URL 均可被 Qwen-Audio 识别
            String dataUrl = "data:audio/wav;base64," + base64Audio;

            MultiModalMessage userMessage = MultiModalMessage.builder()
                    .role(Role.USER.getValue())
                    .content(Arrays.asList(
                            Collections.singletonMap("audio", dataUrl),
                            Collections.singletonMap("text", "请将这段语音内容准确转录为文字，不要包含任何额外的评价。")
                    )).build();

            MultiModalConversationParam param = MultiModalConversationParam.builder()
                    .apiKey(apiKey)
                    .model(audioModel)
                    .messages(Collections.singletonList(userMessage))
                    .build();

            MultiModalConversationResult result = conv.call(param);
            Map<String, Object> content = (Map<String, Object>) result.getOutput().getChoices().getFirst().getMessage().getContent().getFirst();
            String transcription = (String) content.get("text");
            
            log.info("Audio transcription completed: {}", transcription);
            return "[语音转录内容]：\n" + transcription;
            
        } catch (Exception e) {
            log.error("DashScope audio transcription failed", e);
            return "[音频处理失败: " + e.getMessage() + "]";
        }
    }

    /**
     * 文档/代码处理：根据文件名后缀进行针对性文本提取。
     */
    public String extractDocument(byte[] rawData, String fileName) {
        log.info("Preprocessing document: {}, size: {} bytes", fileName, rawData != null ? rawData.length : 0);
        if (rawData == null || rawData.length == 0) return "[文件内容为空]";

        String extension = "";
        int i = fileName.lastIndexOf('.');
        if (i > 0) {
            extension = fileName.substring(i + 1).toLowerCase();
        }

        // 1. 纯文本类直接转码 (Native 处理)
        java.util.List<String> textExts = java.util.Arrays.asList("txt", "md", "java", "py", "js", "ts", "json", "yaml", "yml", "xml", "html", "sh", "sql");
        if (textExts.contains(extension)) {
            return new String(rawData, java.nio.charset.StandardCharsets.UTF_8);
        }

        // 2. 对于复杂格式 (PDF, Word, Excel) 或未知格式，优先尝试使用 MCP 工具进行语义化提取
        log.info("Complex file format detected ({}), attempting extraction via MCP...", extension);
        try {
            // 根据当前发现的工具列表，优先使用 PaddleOCR-VL
            String mcpArgs = String.format("{\"input_data\": \"{{CURRENT_FILE}}\", \"output_mode\": \"simple\", \"file_type\": \"%s\"}", 
                    "pdf".equals(extension) ? "pdf" : "image");

            String mcpResponse = mcpBridgeTool.callMcpTool("PaddleOCR-VL", "paddleocr_vl", mcpArgs);

            if (!mcpResponse.startsWith("Error")) {
                return String.format("[文件 %s 内容提取结果(经由 PaddleOCR-VL)]：\n%s", fileName, mcpResponse);
            }
        } catch (Exception e) {
            log.warn("MCP document extraction failed, falling back...");
        }

        // 尝试 zai-mcp 备选方案
        try {
            // zai-mcp 的 OCR 工具名为 extract_text_from_screenshot，参数为 image_source
            String mcpResponse = mcpBridgeTool.callMcpTool("zai-mcp", "extract_text_from_screenshot", 
                "{\"image_source\": \"{{CURRENT_FILE}}\", \"prompt\": \"请提取并总结该图片或文档的核心内容。\"}");
            
            if (!mcpResponse.startsWith("Error") && !mcpResponse.contains("MCP Error")) {
                return String.format("[文件 %s 内容提取结果(经由 zai-mcp)]：\n%s", fileName, mcpResponse);
            }
        } catch (Exception e) {
            log.debug("zai-mcp fallback also unavailable.");
        }

        // 3. 兜底策略
        return String.format("[文件格式 %s 暂不支持自动提取内容。建议您将其中的核心信息直接粘贴或拍照发送。]", extension);
    }
}
