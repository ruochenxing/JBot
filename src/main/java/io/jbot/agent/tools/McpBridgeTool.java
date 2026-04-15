package io.jbot.agent.tools;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 通用 MCP (Model Context Protocol) 桥接工具。
 */
@Component
@ConditionalOnProperty(prefix = "jbot.mcp", name = "enabled", havingValue = "true")
public class McpBridgeTool implements JBotTool {
    private static final Logger log = LoggerFactory.getLogger(McpBridgeTool.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, McpConnection> connections = new ConcurrentHashMap<>();

    @Value("${jbot.mcp.config-path:mcp_config.json}")
    private String mcpConfigPath;

    @Value("${jbot.agents.defaults.workspace:}")
    private String workspace;

    @PostConstruct
    public void init() {
        try {
            Path configPath = findMcpConfig();
            if (configPath == null || !Files.exists(configPath)) {
                log.warn("No MCP configuration file found.");
                return;
            }

            log.info("Loading MCP configuration from: {}", configPath);
            JsonNode root = mapper.readTree(configPath.toFile());
            JsonNode servers = root.get("mcpServers");
            
            if (servers == null || !servers.isObject()) return;

            Iterator<Map.Entry<String, JsonNode>> fields = servers.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                String name = entry.getKey();
                try {
                    McpConnection conn = new McpConnection(name, parseServerConfig(entry.getValue()));
                    conn.connect();
                    connections.put(name, conn);
                } catch (Exception e) {
                    log.error("Failed to connect to MCP server [{}]: {}", name, e.getMessage());
                }
            }
        } catch (Exception e) {
            log.error("Failed to initialize MCP bridge: {}", e.getMessage());
        }
    }

    private Path findMcpConfig() {
        Path p = Paths.get(mcpConfigPath);
        if (Files.exists(p)) return p;
        if (workspace != null && !workspace.isEmpty()) {
            p = Paths.get(workspace).getParent().resolve("mcp_config.json");
            if (Files.exists(p)) return p;
        }
        p = Paths.get("mcp_config.json");
        if (Files.exists(p)) return p;
        String userHome = System.getProperty("user.home");
        Path claudeConfig = Paths.get(userHome, "Library", "Application Support", "Claude", "claude_desktop_config.json");
        return Files.exists(claudeConfig) ? claudeConfig : null;
    }

    private ServerConfig parseServerConfig(JsonNode node) {
        ServerConfig sc = new ServerConfig();
        sc.command = node.get("command").asText();
        if (node.has("args") && node.get("args").isArray()) {
            for (JsonNode arg : node.get("args")) sc.args.add(arg.asText());
        }
        if (node.has("env") && node.get("env").isObject()) {
            node.get("env").fields().forEachRemaining(e -> sc.env.put(e.getKey(), e.getValue().asText()));
        }
        return sc;
    }

    @PreDestroy
    public void cleanup() {
        connections.values().forEach(McpConnection::close);
    }

    @Tool("列出所有已配置的 MCP 服务器及其提供的工具。")
    public String listMcpTools() {
        if (connections.isEmpty()) {
            String msg = "没有发现已连接的 MCP 服务器。";
            log.info("【工具结果】listMcpTools: {}", msg);
            return msg;
        }
        StringBuilder sb = new StringBuilder("发现以下 MCP 工具：\n");
        connections.forEach((serverName, conn) -> {
            sb.append("\n--- 服务器: ").append(serverName).append(" ---\n");
            try {
                sb.append(conn.sendRequest("tools/list", null));
            } catch (Exception e) {
                sb.append("获取工具列表失败: ").append(e.getMessage());
            }
        });
        String result = sb.toString();
        log.info("【工具结果】listMcpTools: (content length: {})", result.length());
        return result;
    }

    @Tool("调用特定 MCP 服务器上的工具。参数占位符：\n" +
          "1. '{{CURRENT_FILE}}'：替换为当前消息中媒体文件(图片/音频/文档)的本地临时路径；\n" +
          "2. '{{CURRENT_IMAGE_BASE64}}'：替换为文件的 Base64 编码。")
    public String callMcpTool(
            @P("MCP 服务器名称 (例如: zai-mcp)") String serverName,
            @P("工具名称 (例如: search)") String toolName,
            @P("参数的 JSON 字符串 (例如: {\"file_path\": \"{{CURRENT_FILE}}\"})") String argumentsJson
    ) {
        McpConnection conn = connections.get(serverName);
        if (conn == null) {
            String error = "Error: 找不到名为 " + serverName + " 的服务器。";
            log.info("【工具结果】callMcpTool [{}]: {}", toolName, error);
            return error;
        }

        try {
            String processedArgsJson = argumentsJson;
            io.jbot.bus.InboundMessage currentMsg = io.jbot.agent.AgentContext.get();

            if (argumentsJson.contains("{{CURRENT_FILE}}") || argumentsJson.contains("{{CURRENT_IMAGE}}")) {
                if (currentMsg != null && currentMsg.rawData() != null) {
                    String ext = ".tmp";
                    String fileName = (String) currentMsg.metadata().get("fileName");
                    if (fileName != null && fileName.contains(".")) {
                        ext = fileName.substring(fileName.lastIndexOf("."));
                    }
                    File tempFile = File.createTempFile("mcp_media_", ext);
                    tempFile.deleteOnExit();
                    try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                        fos.write(currentMsg.rawData());
                    }
                    processedArgsJson = processedArgsJson.replace("{{CURRENT_FILE}}", tempFile.getAbsolutePath())
                                                         .replace("{{CURRENT_IMAGE}}", tempFile.getAbsolutePath());
                } else {
                    String error = "Error: 当前上下文中没有发现可用的媒体数据。";
                    log.info("【工具结果】callMcpTool [{}]: {}", toolName, error);
                    return error;
                }
            }

            if (processedArgsJson.contains("{{CURRENT_IMAGE_BASE64}}") && currentMsg != null) {
                String base64 = Base64.getEncoder().encodeToString(currentMsg.rawData());
                processedArgsJson = processedArgsJson.replace("{{CURRENT_IMAGE_BASE64}}", base64);
            }

            Map<String, Object> params = Map.of("name", toolName, "arguments", mapper.readValue(processedArgsJson, Map.class));
            String result = conn.sendRequest("tools/call", params);
            log.info("【工具结果】callMcpTool [{} / {}]: {}", serverName, toolName, result.length() > 500 ? result.substring(0, 500) + "..." : result);
            return result;
        } catch (Exception e) {
            log.error("Failed to call MCP tool [{} / {}]", serverName, toolName, e);
            String error = "Error: " + e.getMessage();
            log.info("【工具结果】callMcpTool [{}]: {}", toolName, error);
            return error;
        }
    }

    private static class ServerConfig {
        String command;
        List<String> args = new ArrayList<>();
        Map<String, String> env = new HashMap<>();
    }

    private class McpConnection {
        private final String name;
        private final ServerConfig config;
        private Process process;
        private BufferedWriter writer;
        private BufferedReader reader;
        private final AtomicLong requestId = new AtomicLong(1);

        public McpConnection(String name, ServerConfig config) {
            this.name = name;
            this.config = config;
        }

        public void connect() throws IOException {
            List<String> fullCmd = new ArrayList<>();
            fullCmd.add(config.command);
            fullCmd.addAll(config.args);
            ProcessBuilder pb = new ProcessBuilder(fullCmd);
            if (config.env != null) pb.environment().putAll(config.env);
            this.process = pb.start();
            this.writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            this.reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));

            new Thread(() -> {
                try (BufferedReader err = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                    String line;
                    while ((line = err.readLine()) != null) log.debug("[MCP-{}][STDERR] {}", name, line);
                } catch (IOException ignored) {}
            }, "MCP-Stderr-" + name).start();

            sendRequest("initialize", Map.of("protocolVersion", "2024-11-05", "capabilities", Map.of(), "clientInfo", Map.of("name", "jbot-client", "version", "1.0.0")));
            sendNotification("notifications/initialized", null);
        }

        public synchronized String sendRequest(String method, Object params) throws IOException {
            long targetId = requestId.getAndIncrement();
            Map<String, Object> request = new HashMap<>();
            request.put("jsonrpc", "2.0");
            request.put("id", targetId);
            request.put("method", method);
            if (params != null) request.put("params", params);

            String json = mapper.writeValueAsString(request);
            log.debug("[MCP-{}] Sending request {}: {}", name, targetId, json);
            writer.write(json);
            writer.newLine();
            writer.flush();

            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (!line.startsWith("{")) continue;
                try {
                    JsonNode node = mapper.readTree(line);
                    if (node.has("id") && node.get("id").asLong() == targetId) {
                        log.debug("[MCP-{}] Received matching response: {}", name, line);
                        
                        // --- 核心改进：解析 MCP 响应内容 ---
                        if (node.has("error")) {
                            return "MCP Error: " + node.get("error").get("message").asText();
                        }
                        
                        JsonNode result = node.get("result");
                        if (result != null) {
                            // 处理 tools/list
                            if (result.has("tools")) return mapper.writeValueAsString(result.get("tools"));
                            
                            // 处理 tools/call 的标准返回格式 (content 数组)
                            if (result.has("content") && result.get("content").isArray()) {
                                StringBuilder sb = new StringBuilder();
                                for (JsonNode content : result.get("content")) {
                                    if (content.has("text")) sb.append(content.get("text").asText());
                                }
                                return sb.toString();
                            }
                            // 兜底：返回整个 result 节点
                            return mapper.writeValueAsString(result);
                        }
                        return line;
                    }
                    log.debug("[MCP-{}] Ignoring non-target message: {}", name, line);
                } catch (Exception e) {
                    log.warn("[MCP-{}] Failed to parse line as JSON: {}", name, line);
                }
            }
            throw new IOException("MCP server closed stream while waiting for response ID " + targetId);
        }

        public synchronized void sendNotification(String method, Object params) throws IOException {
            Map<String, Object> notify = Map.of("jsonrpc", "2.0", "method", method, "params", params != null ? params : Map.of());
            writer.write(mapper.writeValueAsString(notify));
            writer.newLine();
            writer.flush();
        }

        public void close() {
            if (process != null) {
                process.destroy();
                try { process.waitFor(2, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                process.destroyForcibly();
            }
        }
    }
}
