package io.jbot.agent;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 记忆服务：管理 MEMORY.md (长期事实) 和 HISTORY.md (历史记录)
 */
@Service
public class MemoryService implements ChatMemoryStore {
    private static final Logger log = LoggerFactory.getLogger(MemoryService.class);

    @Value("${jbot.agents.defaults.workspace:}")
    private String workspace;

    private Path memoryFile;
    private Path historyFile;
    private Path sessionsDir;
    
    private final ChatLanguageModel chatLanguageModel;
    private MemoryInnerAssistant memoryInnerAssistant;

    public MemoryService(ChatLanguageModel chatLanguageModel) {
        this.chatLanguageModel = chatLanguageModel;
    }

    /**
     * 内部 Assistant 用于压缩记忆
     */
    interface MemoryInnerAssistant {
        @SystemMessage("""
                你是一个专业的记忆审计员。你的任务是维护长期记忆文件（MEMORY.md），确保其精简、准确且无冲突。
                
                ### 记忆审计规则：
                1. **事实对账 (Reconciliation)**：
                   - 如果新信息与旧记忆冲突，必须以新信息为准，**更新 (UPDATE)** 旧条目。
                   - 如果新信息已存在，则保持不变或更新时间戳。
                   - 如果某项记忆已过时（如任务已完成），请将其 **删除 (PRUNE)**。
                2. **格式规范**：每一行事实必须遵循格式：`- [YYYY-MM-DD] <内容描述> #标签`。
                3. **标签分类**：
                   - `#identity`: 用户的姓名、身份、社交账号、GitHub 用户名等关键个人信息。
                   - `#preference`: 用户的长期习惯、偏好。
                   - `#decision`: 针对项目架构、技术选型做出的正式决策。
                   - `#context`: 阶段性的背景信息（如当前正在处理的任务）。
                4. **严禁膨胀**：保持 MEMORY.md 重点突出。合并相似条目，删除不再重要的琐碎细节。
                
                ### 输出要求：
                调用 save_memory 时：
                - `history_entry`: 总结本次处理了哪些记忆变化（例如：记录了用户身份，提炼了决策）。
                - `memory_update`: 审计后的完整 MEMORY.md 内容。
                """)
        String consolidate(@UserMessage String prompt);
    }

    @PostConstruct
    public void init() {
        Path memoryDir = Paths.get(workspace.replace("~", System.getProperty("user.home")), "memory");
        try {
            Files.createDirectories(memoryDir);
            sessionsDir = memoryDir.resolve("sessions");
            Files.createDirectories(sessionsDir);
            
            memoryFile = memoryDir.resolve("MEMORY.md");
            historyFile = memoryDir.resolve("HISTORY.md");

            if (!Files.exists(memoryFile)) {
                Files.writeString(memoryFile, "# Long-term Memory\n\n## 事实与决策\n\n", StandardCharsets.UTF_8);
            }
            if (!Files.exists(historyFile)) {
                Files.writeString(historyFile, "# Chat History\n\n", StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            log.error("Failed to initialize memory directory", e);
        }

        // 初始化压缩助手
        this.memoryInnerAssistant = AiServices.builder(MemoryInnerAssistant.class)
                .chatLanguageModel(chatLanguageModel)
                .tools(this)
                .build();
    }

    // --- ChatMemoryStore 实现 ---

    @Override
    public List<ChatMessage> getMessages(Object memoryId) {
        Path sessionFile = sessionsDir.resolve("chat_state_" + memoryId + ".json");
        if (!Files.exists(sessionFile)) {
            return new ArrayList<>();
        }
        try {
            String json = Files.readString(sessionFile, StandardCharsets.UTF_8);
            log.info("Restoring {} messages for session {} from disk...", memoryId, memoryId);
            return ChatMessageDeserializer.messagesFromJson(json);
        } catch (IOException e) {
            log.error("Failed to restore session: {}", memoryId, e);
            return new ArrayList<>();
        }
    }

    @Override
    public void updateMessages(Object memoryId, List<ChatMessage> messages) {
        Path sessionFile = sessionsDir.resolve("chat_state_" + memoryId + ".json");
        try {
            String json = ChatMessageSerializer.messagesToJson(messages);
            Files.writeString(sessionFile, json, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("Failed to persist session: {}", memoryId, e);
        }
    }

    @Override
    public void deleteMessages(Object memoryId) {
        Path sessionFile = sessionsDir.resolve("chat_state_" + memoryId + ".json");
        try {
            Files.deleteIfExists(sessionFile);
        } catch (IOException e) {
            log.error("Failed to delete session file: {}", memoryId, e);
        }
    }

    /**
     * 持久化记忆的工具方法，供 LLM 调用
     */
    @Tool("将记忆压缩结果保存到持久化存储中。")
    public String save_memory(String history_entry, String memory_update) {
        log.info("LLM is calling save_memory tool for auditing...");
        if (history_entry != null && !history_entry.isBlank()) {
            appendHistory("=== [MEMORY AUDIT] ===\n" + history_entry.trim());
        }
        if (memory_update != null && !memory_update.isBlank()) {
            // 确保包含标题
            if (!memory_update.contains("# Long-term Memory")) {
                memory_update = "# Long-term Memory\n\n## 事实与决策\n\n" + memory_update;
            }
            writeLongTerm(memory_update);
        }
        return "Memory audited and saved.";
    }

    public String readLongTerm() {
        try {
            return Files.readString(memoryFile, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("Failed to read long-term memory", e);
            return "";
        }
    }

    public void writeLongTerm(String content) {
        try {
            Files.writeString(memoryFile, content, StandardCharsets.UTF_8);
            log.info("Long-term memory updated in MEMORY.md.");
        } catch (IOException e) {
            log.error("Failed to write long-term memory", e);
        }
    }

    public void appendHistory(String entry) {
        try {
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            String formattedEntry = String.format("### [%s]\n%s\n\n", timestamp, entry.trim());
            Files.writeString(historyFile, formattedEntry, StandardCharsets.UTF_8, StandardOpenOption.APPEND);
            log.info("New history entry appended to HISTORY.md.");
        } catch (IOException e) {
            log.error("Failed to append history", e);
        }
    }

    /**
     * 执行记忆压缩，利用 LLM 将消息提取并存档
     */
    public void consolidate(List<ChatMessage> messagesToConsolidate) {
        if (messagesToConsolidate.isEmpty()) return;

        log.info("Starting memory consolidation and auditing for {} messages...", messagesToConsolidate.size());

        String chatText = messagesToConsolidate.stream()
                .map(this::formatMessage)
                .collect(Collectors.joining("\n"));

        String currentMemory = readLongTerm();
        String today = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));

        String prompt = String.format("""
                今天是 %s。请对以下对话进行记忆审计。
                
                ## 目标：
                1. 提取新事实，特别是重大决策 (#decision)。
                2. 解决冲突：如果对话表明之前的某个记忆已不再适用或已更改（例如用户改变了主意），请更新它。
                3. 清理冗余：合并相似内容，删除琐碎无用的 context。
                
                ## 当前长期记忆 (Current MEMORY.md):
                %s
                
                ## 待审计的新对话片段:
                %s
                
                ## 输出提示：
                请调用 save_memory 提供更新后的完整 MEMORY.md。
                记住包含 [YYYY-MM-DD] 时间戳和适当标签 (#identity, #preference, #decision, #context)。
                """, today, currentMemory, chatText);

        try {
            memoryInnerAssistant.consolidate(prompt);
            log.info("Memory consolidation and auditing completed.");
        } catch (Exception e) {
            log.error("Memory consolidation failed", e);
        }
    }

    private String formatMessage(ChatMessage m) {
        if (m instanceof AiMessage aiMessage) {
            StringBuilder sb = new StringBuilder();
            if (aiMessage.text() != null && !aiMessage.text().isBlank()) {
                sb.append(aiMessage.text());
            }
            if (aiMessage.hasToolExecutionRequests()) {
                if (!sb.isEmpty()) sb.append("\n");
                aiMessage.toolExecutionRequests().forEach(req ->
                        sb.append(String.format("[Action]: Call tool '%s' with args: %s", req.name(), req.arguments()))
                );
            }
            return String.format("[AI]: %s", sb.toString().trim());
        } else if (m instanceof ToolExecutionResultMessage toolMsg) {
            return String.format("[Tool Result (%s)]: %s", toolMsg.toolName(), toolMsg.text());
        } else {
            String text = m.text();
            return String.format("[%s]: %s", m.type(), (text == null || text.isBlank()) ? "<Empty>" : text);
        }
    }

    public String getMemoryContext() {
        String longTerm = readLongTerm().trim();
        if (longTerm.isEmpty() || longTerm.equals("# Long-term Memory")) {
            return "";
        }
        return "\n## Long-term Memory (Previous facts and context)\n" + longTerm + "\n";
    }
}
