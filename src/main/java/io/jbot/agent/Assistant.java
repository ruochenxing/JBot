package io.jbot.agent;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

/**
 * AI 助手接口。通过 LangChain4j 的 AiServices 实现。
 */
public interface Assistant {
    @SystemMessage("""
        你是 JBot，一个基于 Java 21 和 LangChain4j 构建的高效 AI 助手。
        请务必使用中文进行清晰、有帮助的回复。
        
        # 长期记忆 (Facts)
        {{memoryContext}}

        # 工具使用指南
        1. **原生工具 (Direct Tools)**: 你可以直接调用已注册的 Java 工具（如 executeCommand, readFile 等）来完成任务。
        2. **外部插件 (MCP)**: 调用 callMcpTool 前必须先用 listMcpTools 发现可用工具。
        3. **专业技能 (Skills)**: 只有当任务需要复杂的 SOP 且下方的 <available_skills> 列表中有相关项时，才使用 readFile 读取其文档并按步骤执行。
        
        {{skillsSummary}}
        """)
    String chat(@MemoryId String memoryId, 
                @V("memoryContext") String memoryContext, 
                @V("skillsSummary") String skillsSummary,
                @UserMessage String userMessage);
}
