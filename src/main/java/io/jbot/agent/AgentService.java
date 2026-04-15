package io.jbot.agent;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.chat.ChatLanguageModel;
import io.jbot.agent.tools.ComputerTool;
import io.jbot.agent.tools.LocalBrowserTool;
import io.jbot.agent.tools.ScreenshotTool;
import io.jbot.bus.InboundMessage;
import io.jbot.bus.MessageBus;
import io.jbot.bus.OutboundMessage;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;

/**
 * 核心 Agent 处理引擎。
 * 遵循“预处理 + 主模型路由”原则，处理包括文本、多媒体在内的所有消息。
 */
@Service
public class AgentService {
    private static final Logger log = LoggerFactory.getLogger(AgentService.class);

    @Value("${llm.dashscope.api-key:}")
    private String apiKey;

    @Value("${llm.dashscope.multimodal-model:}")
    private String multiModalModelName;

    @Value("${jbot.llm.provider:}")
    private String llmProvider;

    private final MessageBus messageBus;
    private final Assistant assistant;
    private final MemoryService memoryService;
    private final ChatMemoryProvider chatMemoryProvider;
    private final PreProcessorService preProcessorService;
    private final SkillService skillService;
    private final ChatLanguageModel chatLanguageModel;
    private final org.springframework.beans.factory.ObjectProvider<LocalBrowserTool> localBrowserToolProvider;
    private final org.springframework.beans.factory.ObjectProvider<ScreenshotTool> screenshotToolProvider;

    public AgentService(MessageBus messageBus, 
                        Assistant assistant, 
                        MemoryService memoryService, 
                        ChatMemoryProvider chatMemoryProvider,
                        PreProcessorService preProcessorService,
                        SkillService skillService,
                        ChatLanguageModel chatLanguageModel,
                        org.springframework.beans.factory.ObjectProvider<LocalBrowserTool> localBrowserToolProvider,
                        org.springframework.beans.factory.ObjectProvider<ScreenshotTool> screenshotToolProvider) {
        this.messageBus = messageBus;
        this.assistant = assistant;
        this.memoryService = memoryService;
        this.chatMemoryProvider = chatMemoryProvider;
        this.preProcessorService = preProcessorService;
        this.skillService = skillService;
        this.chatLanguageModel = chatLanguageModel;
        this.localBrowserToolProvider = localBrowserToolProvider;
        this.screenshotToolProvider = screenshotToolProvider;
    }

    @PostConstruct
    public void startAgentLoop() {
        Thread.ofVirtual().name("AgentLoop").start(() -> {
            log.info("Integrated Agent processing loop started. Provider: {}", llmProvider);
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    InboundMessage inbound = messageBus.takeInbound();
                    log.info("receive {} message from {}: {}", inbound.msgType(), inbound.sender(), inbound.content());
                    
                    // 设置当前线程上下文
                    AgentContext.set(inbound);
                    
                    try {
                        // 1. 获取记忆上下文
                        String memoryContext = memoryService.getMemoryContext();
                        // 2. 获取技能上下文
                        String skillsSummary = skillService.buildSkillsSummary() + "\n" + skillService.getAlwaysSkillsContent();

                        // 3. AI 预处理 (将多媒体降维为文本描述)
                        String finalPrompt = processInboundContent(inbound);
                        if (isNonText(inbound)) {
                            memoryService.appendHistory("USER: [发送了多媒体消息] 视觉/语音描述内容如下：\n" + finalPrompt);
                        } else {
                            memoryService.appendHistory("USER: " + finalPrompt);
                        }

                        // 4. AI 处理 (包含异常处理和截图)
                        String aiResponse;
                        try {
                            aiResponse = assistant.chat(inbound.sender(), memoryContext, skillsSummary, finalPrompt);
                        } catch (Exception e) {
                            log.error("AI processing failed, attempting to capture screenshot...", e);
                            ScreenshotTool screenshotTool = screenshotToolProvider.getIfAvailable();
                            if (screenshotTool != null) {
                                String screenshotStatus = screenshotTool.takeFullScreenshot();
                                aiResponse = "抱歉，处理您的请求时发生了错误：\n" + e.getMessage() + "\n\n系统已自动截取当前屏幕，状态：" + screenshotStatus;
                            } else {
                                aiResponse = "抱歉，处理您的请求时发生了错误：\n" + e.getMessage() + "\n(由于 ScreenshotTool 已关闭，无法提供故障截图)";
                            }
                        }

                        // 4. 实时记录对话到历史文件 (AI 回复)
                        memoryService.appendHistory("AI: " + aiResponse);
                        // 5. 发布回复
                        messageBus.publishOutbound(new OutboundMessage(
                                inbound.sender(),
                                aiResponse,
                                inbound.channel()
                        ));
                    } finally {
                        // 确保清除上下文
                        AgentContext.clear();
                    }
                    
                    // 6. 记忆压缩
                    checkAndConsolidateMemory(inbound.sender());
                } catch (InterruptedException e) {
                    log.warn("Agent loop interrupted.");
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    log.error("Error processing message in Agent loop", e);
                }
            }
        });
    }

    private boolean isNonText(InboundMessage inbound) {
        String msgType = inbound.msgType();
        if ("post".equalsIgnoreCase(msgType)) {
            return inbound.rawData() != null;
        }
        return "image".equalsIgnoreCase(msgType) || 
               "audio".equalsIgnoreCase(msgType) || 
               "video".equalsIgnoreCase(msgType);
    }

    /**
     * 根据消息类型进行预处理，将多媒体信息“降维”为详细的文本描述
     */
    private String processInboundContent(InboundMessage inbound) {
        String msgType = inbound.msgType();
        String originalContent = inbound.content();// 用户提交的内容
        
        String result;
        switch (msgType.toLowerCase()) {
            case "image":
                String imageDesc = preProcessorService.describeImage(inbound.rawData(), null);
                result = String.format("[图片内容描述]：%s\n[用户附言]：%s",
                        imageDesc, originalContent != null ? originalContent : "");
                break;
            case "post":
                if (inbound.rawData() == null) {
                    result = originalContent;
                }
                else {
                    // 这里调用视觉模型来获取图片的详细描述
                    String imageDesc1 = preProcessorService.describeImage(inbound.rawData(), originalContent);
                    result = String.format("[图片内容描述]：\n%s\n\n[用户附言]：%s",
                            imageDesc1, (originalContent != null ? originalContent : ""));
                }
                break;
            case "audio":
                String transcription = preProcessorService.transcribeAudio(inbound.rawData());
                result = String.format("[语音转录内容]：\n%s\n\n[用户附言]：%s", transcription, originalContent != null ? originalContent : "");
                break;
            case "file":
                String fileName = (String) inbound.metadata().get("fileName");
                String fileText = preProcessorService.extractDocument(inbound.rawData(), fileName != null ? fileName : "file");
                result = String.format("[用户发送了一个文件: %s]\n【文件内容提取】：\n%s\n\n[用户附言]：%s",
                        fileName != null ? fileName : "未知文件名", fileText, originalContent != null ? originalContent : "");
                break;
            case "text":
                result = originalContent;
                break;
            default:
                log.error("Unknown message type: {}", msgType);
                result = originalContent;
        }

        if (!StringUtils.hasText(result)) {
            return "(空消息)";
        }
        return result;
    }

    // 记录每个会话最后一次压缩到的消息 Marker，用于增量压缩且不删除原始消息
    private final Map<String, ChatMessage> lastConsolidatedMarkers = new java.util.concurrent.ConcurrentHashMap<>();

    private void checkAndConsolidateMemory(String memoryId) {
        ChatMemory chatMemory = chatMemoryProvider.get(memoryId);
        List<ChatMessage> messages = chatMemory.messages();

        // 策略调整：
        // 1. 提高阈值，给原始对话留出足够的“热语境”窗口 (threshold = 50)。
        // 2. 始终在内存中保留最近的 20 条消息 (keepCount = 20)，不进行物理删除。
        // 3. 只有当消息总数超过 threshold 时，才将较旧的部分增量归档到长期记忆。
        int threshold = 50;
        int keepCount = 20;

        if (messages.size() < threshold) {
            return;
        }

        // 确定本次压缩的起始点
        int startIndex = 0;
        ChatMessage lastMarker = lastConsolidatedMarkers.get(memoryId);
        if (lastMarker != null) {
            int markerIndex = messages.indexOf(lastMarker);
            if (markerIndex != -1) {
                // 如果找到了上次的标记，从下一条开始
                startIndex = markerIndex + 1;
            }
            // 如果没找到，说明上次的标记已经被 ChatMemory 的滑动窗口自动弹出了，则从 0 开始
        }

        // 确定本次压缩的结束点（保留最近的 keepCount 条消息）
        int endIndex = messages.size() - keepCount;

        // 如果没有新消息需要归档，直接返回
        if (endIndex <= startIndex) {
            return;
        }

        // 验证：如果最后一条消息涉及工具调用，通常意味着对话未结束，此时暂不执行归档以保证一致性
        ChatMessage lastMsg = messages.getLast();
        if (lastMsg instanceof AiMessage ai && ai.hasToolExecutionRequests()) {
            return;
        }
        if (lastMsg instanceof ToolExecutionResultMessage) {
            return;
        }

        log.info("Consolidating memory for {}. Processing messages from index {} to {}. Total size: {}", 
                memoryId, startIndex, endIndex, messages.size());

        // 执行归档：提取事实到 MEMORY.md 和 HISTORY.md
        List<ChatMessage> toArchive = messages.subList(startIndex, endIndex);
        memoryService.consolidate(toArchive);

        // 更新标记点，不再执行 chatMemory.clear()，保持原始对话完整
        lastConsolidatedMarkers.put(memoryId, messages.get(endIndex - 1));

        log.info("Memory consolidated for {}. Marker updated, raw messages preserved.", memoryId);
    }

}
