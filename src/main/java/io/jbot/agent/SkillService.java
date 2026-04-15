package io.jbot.agent;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 技能加载器：管理和加载 Markdown 格式的技能指令。
 */
@Service
public class SkillService {
    private static final Logger log = LoggerFactory.getLogger(SkillService.class);

    @Value("${jbot.agents.defaults.workspace:}")
    private String workspaceDir;

    private final Map<String, SkillInfo> loadedSkills = new HashMap<>();
    private final Yaml yaml = new Yaml();

    public record SkillInfo(
            String name,
            String description,
            String location,
            boolean available,
            String missingRequirements,
            String content,
            Map<String, Object> metadata
    ) {
    }

    @PostConstruct
    public void init() {
        refreshSkills();
    }

    public synchronized void refreshSkills() {
        loadedSkills.clear();
        log.info("Refreshing skills from {}/skills", workspaceDir);

        // 1. 加载内置技能
//        loadFromDirectory(Paths.get(builtinSkillsDir), "builtin");

        // 2. 加载工作区技能 (覆盖内置)
        Path workspaceSkillsPath = Paths.get(workspaceDir, "skills");
        if (Files.exists(workspaceSkillsPath)) {
            loadFromDirectory(workspaceSkillsPath);
        }
        log.info("Loaded {} skills, names: {}", loadedSkills.size(), loadedSkills.keySet());
    }

    private void loadFromDirectory(Path dir) {
        if (!Files.exists(dir) || !Files.isDirectory(dir)) return;

        try (var stream = Files.list(dir)) {
            stream.filter(Files::isDirectory).forEach(skillDir -> {
                Path skillFile = skillDir.resolve("SKILL.md");
                if (Files.exists(skillFile)) {
                    parseAndAddSkill(skillDir.getFileName().toString(), skillFile);
                }
            });
        } catch (IOException e) {
            log.error("Failed to list skills in {}", dir, e);
        }
    }

    private void parseAndAddSkill(String name, Path path) {
        try {
            String fullContent = Files.readString(path);
            Map<String, Object> metadata = parseFrontmatter(fullContent);
            String description = (String) metadata.getOrDefault("description", name);
            // 环境检查
            List<String> missing = checkRequirements(metadata);
            boolean available = missing.isEmpty();
            String missingStr = String.join(", ", missing);
            if (missingStr.equalsIgnoreCase("disabled")) {
                return;
            }
            SkillInfo info = new SkillInfo(
                    name,
                    description,
                    path.toAbsolutePath().toString(),
                    available,
                    missingStr,
                    stripFrontmatter(fullContent),
                    metadata
            );

            loadedSkills.put(name, info);
        } catch (IOException e) {
            log.error("Failed to read skill file: {}", path, e);
        }
    }

    private Map<String, Object> parseFrontmatter(String content) {
        if (content.startsWith("---")) {
            Pattern pattern = Pattern.compile("^---\\n(.*?)\\n---", Pattern.DOTALL);
            Matcher matcher = pattern.matcher(content);
            if (matcher.find()) {
                try {
                    return yaml.load(matcher.group(1));
                } catch (Exception e) {
                    log.warn("Failed to parse YAML frontmatter", e);
                }
            }
        }
        return new HashMap<>();
    }

    private String stripFrontmatter(String content) {
        if (content.startsWith("---")) {
            return content.replaceFirst("^---.*?\\n---\\n", "").strip();
        }
        return content;
    }

    private List<String> checkRequirements(Map<String, Object> skillHeaderInfo) {
        List<String> missing = new ArrayList<>();
        Map<String, Object> metadata = (Map<String, Object>) skillHeaderInfo.get("metadata");
        if (metadata == null) return missing;

        Object botMeta = metadata.get("jbot");
        if (botMeta instanceof Map<?, ?> meta) {
            Object requires = meta.get("requires");
            if (requires instanceof Map<?, ?> req) {
                // 检查 bins
                Object bins = req.get("bins");
                if (bins instanceof List<?> binList) {
                    for (Object b : binList) {
                        if (!isCommandAvailable(b.toString())) {
                            missing.add("CLI: " + b);
                        }
                    }
                }
                // 检查 env
                Object envs = req.get("env");
                if (envs instanceof List<?> envList) {
                    for (Object e : envList) {
                        if (System.getenv(e.toString()) == null) {
                            missing.add("ENV: " + e);
                        }
                    }
                }
            }
            Object enable = meta.get("enable");
            if (enable != null && !(boolean) enable) {
                missing.add("disabled");
            }
        }
        return missing;
    }

    private boolean isCommandAvailable(String command) {
        String os = System.getProperty("os.name").toLowerCase();
        String checkCmd = os.contains("win") ? "where " + command : "which " + command;
        try {
            Process process = Runtime.getRuntime().exec(checkCmd);
            return process.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    public String buildSkillsSummary() {
        StringBuilder sb = new StringBuilder("<available_skills>\n");
        sb.append("  <!-- To use any of these skills, you MUST first 'readFile' their 'location' and follow its instructions. -->\n");
        loadedSkills.values().stream()
                .sorted(Comparator.comparing(SkillInfo::name))
                .forEach(s -> {
                    sb.append("  <skill>\n");
                    sb.append("    <name>").append(escapeXml(s.name())).append("</name>\n");
                    sb.append("    <description>").append(escapeXml(s.description())).append("</description>\n");
                    sb.append("    <location>").append(escapeXml(s.location())).append("</location>\n");
                    if (!s.available()) {
                        sb.append("    <status>unavailable</status>\n");
                        sb.append("    <requires>").append(escapeXml(s.missingRequirements())).append("</requires>\n");
                    }
                    sb.append("  </skill>\n");
                });
        sb.append("</available_skills>");
        return sb.toString();
    }

    /**
     * 在 SKILL.md 的 YAML 元数据（Frontmatter）中，你可以定义一个 always: true 的属性。
     * 普通技能：只会出现在 <available_skills> 列表中（只有名称和简介）。
     * Agent 如果想用，必须先调用 readFile 工具去读取具体的 Markdown 内容。这样可以节省 Token，因为只有在需要时才加载详细指令。
     * 始终加载的技能 (always: true)：这个方法会遍历所有已加载的技能，找到那些标记了 always: true 的技能，把它们的全文直接读出来拼在一起。
     * 这种机制适用于那些极其重要、高频使用，或者作为 Agent 行为准则 的技能
     */
    public String getAlwaysSkillsContent() {
        StringBuilder sb = new StringBuilder();
        loadedSkills.values().stream()
                .filter(SkillInfo::available)
                .filter(s -> {
                    Object jbot = s.metadata().get("jbot");
                    if (jbot instanceof Map<?, ?> m) {
                        return Boolean.TRUE.equals(m.get("always"));
                    }
                    return Boolean.TRUE.equals(s.metadata().get("always"));
                })
                .forEach(s -> {
                    sb.append("\n\n---\n\n### Skill: ").append(s.name()).append("\n\n")
                            .append(s.content());
                });
        return sb.toString();
    }

    private String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
