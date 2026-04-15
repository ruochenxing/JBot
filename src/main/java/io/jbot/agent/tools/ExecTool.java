package io.jbot.agent.tools;

import dev.langchain4j.agent.tool.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Shell 命令执行工具。
 * 同步 Python 版的安全策略：黑名单过滤、工作区限制、输出截断。
 */
@Component
@ConditionalOnProperty(prefix = "jbot.tools.exec", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ExecTool implements JBotTool {
    private static final Logger log = LoggerFactory.getLogger(ExecTool.class);

    // 命令执行超时时间
    @Value("${jbot.tools.exec.timeout:60}")
    private int timeout;

    // 命令作用目录限制
    @Value("${jbot.tools.restrict-to-workspace:true}")
    private boolean restrictToWorkspace;

    // 默认目录配置
    @Value("${jbot.agents.defaults.workspace:}")
    private String workspace;

    // 危险指令黑名单
    private static final List<Pattern> DENY_PATTERNS = List.of(
            Pattern.compile("(?i)\\brm\\s+-[rf]{1,2}\\b"),
            Pattern.compile("(?i)\\bdel\\s+/[fq]\\b"),
            Pattern.compile("(?i)\\brmdir\\s+/s\\b"),
            Pattern.compile("(?i)(?:^|[;&|]\\s*)format\\b"),
            Pattern.compile("(?i)\\b(mkfs|diskpart)\\b"),
            Pattern.compile("(?i)\\bdd\\s+if="),
            Pattern.compile("(?i)>\\s*/dev/sd"),
            Pattern.compile("(?i)\\b(shutdown|reboot|poweroff)\\b"),
            Pattern.compile("(?i):\\(\\)\\s*\\{.*};\\s*:")
    );

    @Tool("执行 Shell 命令并返回其输出结果。支持 Bash 语法。请谨慎使用，危险指令会被拦截。")
    public String executeCommand(String command, String workingDir) {
        String effectiveCwd = (workingDir != null && !workingDir.isEmpty()) ? workingDir : resolveWorkspace();
        effectiveCwd = effectiveCwd.replace("~", System.getProperty("user.home"));
        // 1. 安全检查, 防止执行非法命令
        String guardError = guardCommand(command, effectiveCwd);
        if (guardError != null) {
            return guardError;
        }

        log.info("【工具调用】Executing shell command: [{}] in {}", command, effectiveCwd);

        try {
            ProcessBuilder pb = new ProcessBuilder();
            // 兼容 Unix-like 系统，使用 bash -c
            pb.command("bash", "-c", command);
            pb.directory(Paths.get(effectiveCwd).toFile());
            pb.redirectErrorStream(true);

            Process process = pb.start();
            
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String output = reader.lines().collect(Collectors.joining("\n"));
                
                boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);
                if (!finished) {
                    process.destroyForcibly();
                    String error = "Error: Command timed out after " + timeout + " seconds";
                    log.info("【工具结果】executeCommand: {}", error);
                    return error;
                }

                // 2. 结果截断：防止超长输出撑爆 LLM 的上下文窗口
                int maxLen = 10000;
                if (output.length() > maxLen) {
                    output = output.substring(0, maxLen) + "\n... (truncated, " + (output.length() - maxLen) + " more chars)";
                }

                String result = output.isEmpty() ? "(No output)" : output;
                log.info("【工具结果】executeCommand: {}", result);
                return result;
            }
        } catch (Exception e) {
            log.error("Failed to execute command", e);
            String error = "Error: " + e.getMessage();
            log.info("【工具结果】executeCommand: {}", error);
            return error;
        }
    }

    private String guardCommand(String command, String cwd) {
        String lower = command.toLowerCase();
        for (Pattern p : DENY_PATTERNS) {
            if (p.matcher(lower).find()) {
                return "Error: Command blocked by safety guard (dangerous pattern detected).";
            }
        }

        if (restrictToWorkspace) {
            if (command.contains("..") || command.contains("../") || command.contains("..\\")) {
                return "Error: Path traversal attempt detected, command blocked.";
            }
        }
        return null;
    }

    private String resolveWorkspace() {
        String path = workspace.replace("~", System.getProperty("user.home"));
        return Paths.get(path).toAbsolutePath().toString();
    }
}
