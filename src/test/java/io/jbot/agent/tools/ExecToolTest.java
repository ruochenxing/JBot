package io.jbot.agent.tools;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ExecToolTest {

    private ExecTool execTool;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        execTool = new ExecTool();
        ReflectionTestUtils.setField(execTool, "workspace", tempDir.toString());
        ReflectionTestUtils.setField(execTool, "timeout", 5);
        ReflectionTestUtils.setField(execTool, "restrictToWorkspace", false);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void should_execute_simple_command() {
        String result = execTool.executeCommand("echo 'Hello World'", null);
        System.out.println(result);
        assertThat(result).contains("Hello World");
    }

    @Test
    void should_block_dangerous_command() {
        // 不能执行 rm -rf
        String result = execTool.executeCommand("rm -rf a.txt", null);
        System.out.println(result);
        assertThat(result).contains("Error: Command blocked by safety guard");
    }

    @Test
    void should_block_path_traversal_if_restricted() {
        // 不能访问非工作目录
        ReflectionTestUtils.setField(execTool, "restrictToWorkspace", true);
        String result = execTool.executeCommand("ls ../../../", null);
        System.out.println(result);
        assertThat(result).contains("Error: Path traversal attempt detected");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void should_timeout_long_running_command() {
        ReflectionTestUtils.setField(execTool, "timeout", 1);
        String result = execTool.executeCommand("sleep 5", null);
        System.out.println(result);
        assertThat(result).contains("Error: Command timed out");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void should_truncate_large_output() {
        // Generate more than 10000 characters
        String result = execTool.executeCommand("for i in {1..2000}; do echo 'counting to ten'; done", null);
        System.out.println(result);
        assertThat(result).contains("truncated");
        assertThat(result.length()).isLessThanOrEqualTo(11000); // 10000 + some buffer for the truncation message
    }
}
