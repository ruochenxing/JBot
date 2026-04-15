package io.jbot.agent.tools;

import dev.langchain4j.agent.tool.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 文件读写工具，提供安全的文件访问能力。
 * 同步 Python 版逻辑：读取上限限制、精确匹配编辑、目录列表显示。
 */
@Component
@ConditionalOnProperty(prefix = "jbot.tools.file", name = "enabled", havingValue = "true", matchIfMissing = true)
public class FileTool implements JBotTool {
    private static final Logger log = LoggerFactory.getLogger(FileTool.class);
    
    // 约 128 KB，防止大文件撑爆 LLM 上下文
    private static final int MAX_CHARS = 128_000;

    @Value("${jbot.agents.defaults.workspace:}")
    private String workspace;

    // 限制工作目录只能是当前目录
    @Value("${jbot.tools.restrict-to-workspace:true}")
    private boolean restrictToWorkspace;

    @Tool("从本地文件系统读取文件内容。")
    public String readFile(String filePath) {
        log.info("【工具调用】Reading file: {}", filePath);
        try {
            Path path = resolvePath(filePath);
            if (!Files.exists(path)) {
                String error = "Error: File not found at " + filePath;
                log.info("【工具结果】readFile: {}", error);
                return error;
            }
            if (Files.isDirectory(path)) {
                String error = "Error: " + filePath + " is a directory. Use listDir to see contents.";
                log.info("【工具结果】readFile: {}", error);
                return error;
            }

            long size = Files.size(path);
            if (size > MAX_CHARS * 4) {
                String error = "Error: File too large (" + size + " bytes). Use exec tool with head/tail to read portions.";
                log.info("【工具结果】readFile: {}", error);
                return error;
            }

            String content = Files.readString(path, StandardCharsets.UTF_8);
            String result;
            if (content.length() > MAX_CHARS) {
                result = content.substring(0, MAX_CHARS) + "\n\n... (truncated - file is " + content.length() + " chars)";
            } else {
                result = "\"" + content + "\"";
            }
            log.info("【工具结果】readFile (size: {}): {}", size, result.length() > 100 ? result.substring(0, 100) + "..." : result);
            return result;
        } catch (Exception e) {
            log.error("Failed to read file", e);
            String error = "Error reading file: " + e.getMessage();
            log.info("【工具结果】readFile: {}", error);
            return error;
        }
    }

    @Tool("将文本内容写入本地文件。会覆盖已有文件，如果父目录不存在会自动创建。")
    public String writeFile(String filePath, String content) {
        log.info("【工具调用】Writing to file: {}", filePath);
        try {
            Path path = resolvePath(filePath);
            Files.createDirectories(path.getParent());
            Files.writeString(path, content, StandardCharsets.UTF_8);
            String result = "Successfully wrote " + content.length() + " bytes to " + filePath;
            log.info("【工具结果】writeFile: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Failed to write to file", e);
            String error = "Error writing to file: " + e.getMessage();
            log.info("【工具结果】writeFile: {}", error);
            return error;
        }
    }

    @Tool("通过替换文本来编辑文件。oldText 必须在文件中精确存在且仅出现一次。")
    public String editFile(String filePath, String oldText, String newText) {
        log.info("【工具调用】Editing file: {}", filePath);
        try {
            Path path = resolvePath(filePath);
            if (!Files.exists(path)) {
                String error = "Error: File not found: " + filePath;
                log.info("【工具结果】editFile: {}", error);
                return error;
            }

            String content = Files.readString(path, StandardCharsets.UTF_8);
            if (!content.contains(oldText)) {
                String error = "Error: oldText not found in file. Please ensure you provided the exact text.";
                log.info("【工具结果】editFile: {}", error);
                return error;
            }

            // 检查 oldText 是否唯一
            int firstIndex = content.indexOf(oldText);
            if (content.indexOf(oldText, firstIndex + 1) != -1) {
                String error = "Warning: oldText appears multiple times. Please provide more context to make it unique.";
                log.info("【工具结果】editFile: {}", error);
                return error;
            }

            String newContent = content.replace(oldText, newText);
            Files.writeString(path, newContent, StandardCharsets.UTF_8);
            String result = "Successfully edited " + filePath;
            log.info("【工具结果】editFile: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Failed to edit file", e);
            String error = "Error editing file: " + e.getMessage();
            log.info("【工具结果】editFile: {}", error);
            return error;
        }
    }

    @Tool("列出指定目录下的内容。")
    public String listDir(String dirPath) {
        log.info("【工具调用】Listing directory: {}", dirPath);
        try {
            Path path = resolvePath(dirPath);
            if (!Files.exists(path)) {
                String error = "Error: Directory not found: " + dirPath;
                log.info("【工具结果】listDir: {}", error);
                return error;
            }
            if (!Files.isDirectory(path)) {
                String error = "Error: Not a directory: " + dirPath;
                log.info("【工具结果】listDir: {}", error);
                return error;
            }

            try (Stream<Path> stream = Files.list(path)) {
                List<String> items = stream
                        .sorted()
                        .map(p -> (Files.isDirectory(p) ? "📁 " : "📄 ") + p.getFileName().toString())
                        .collect(Collectors.toList());

                String result;
                if (items.isEmpty()) {
                    result = "Directory " + dirPath + " is empty.";
                } else {
                    result = String.join("\n", items);
                }
                log.info("【工具结果】listDir: {}", result);
                return result;
            }
        } catch (Exception e) {
            log.error("Failed to list directory", e);
            String error = "Error listing directory: " + e.getMessage();
            log.info("【工具结果】listDir: {}", error);
            return error;
        }
    }

    private Path resolvePath(String pathStr) throws IOException {
        Path p = Paths.get(pathStr.replace("~", System.getProperty("user.home")));
        Path wsPath = Paths.get(workspace.replace("~", System.getProperty("user.home"))).toAbsolutePath();
        
        Path resolved = p.isAbsolute() ? p : wsPath.resolve(p);
        resolved = resolved.normalize();

        if (restrictToWorkspace && !resolved.startsWith(wsPath)) {
            throw new SecurityException("Access denied: Path " + pathStr + " is outside workspace " + workspace);
        }
        return resolved;
    }
}
