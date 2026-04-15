# JBot 项目架构参考 (Gemini CLI)

## 项目概览
JBot 是一个基于 **Spring Boot 3.4** 和 **Java 21 (虚拟线程)** 构建的高级 AI Agent 框架，使用 **LangChain4j** 作为核心引擎。

## 核心架构原则
1. **消息驱动与解耦**：
   - 使用 `io.jbot.bus.MessageBus` 作为核心总线，连接外部渠道（如 `FeishuChannel`）与 AI 处理逻辑。
   - `AgentService` 通过虚拟线程 (`Thread.ofVirtual()`) 启动异步循环处理消息，具备高并发处理能力。

2. **多模态预处理 (Pre-processing)**：
   - 所有的非文本输入（图片、语音、文件）在进入 LLM 路由前，必须先经过 `PreProcessorService` 进行“降维”处理。
   - 视觉、转录和文档提取结果将作为 Context 提交给 LLM，确保模型能在纯文本语境下理解多模态内容。

3. **分层记忆系统 (Hierarchical Memory)**：
   - **热记忆**：内存中保留最近 20 条消息。
   - **长期事实**：`workspace/memory/MEMORY.md` 存储 AI 提取的结构化事实。
   - **历史归档**：`workspace/memory/HISTORY.md` 存储压缩后的对话摘要。
   - **压缩触发**：当消息达到 50 条时自动执行归档逻辑。

4. **动态技能系统 (Skills)**：
   - 技能以 Markdown 形式定义在 `workspace/skills/` 目录下。
   - **延迟加载**：Agent 默认仅知晓可用技能的 `<name>` 和 `<description>`。需要执行特定任务时，LLM 必须先通过 `FileTool.readFile` 获取技能详情并按步骤操作。

5. **稳健性保障**：
   - 集成 Playwright (`LocalBrowserTool`)，在 AI 处理异常时自动截取当前屏幕，并可将截图反馈给用户协助调试。

## 核心路径参考
- **业务代码**：`src/main/java/io/jbot/`
- **技能 SOP**：`workspace/skills/`
- **持久化记忆**：`workspace/memory/`
- **主配置**：`src/main/resources/application.yml`
