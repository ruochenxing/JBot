package io.jbot.agent.tools;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class FileToolTest {

    private FileTool fileTool;

    Path workspaceDir = Path.of("/Users/xxx/Documents/myprojects/jbot/workspace");

    @BeforeEach
    void setUp() {
        fileTool = new FileTool();
        ReflectionTestUtils.setField(fileTool, "workspace", workspaceDir.toString());
        ReflectionTestUtils.setField(fileTool, "restrictToWorkspace", true);
    }

    @Test
    void should_write_and_read_file() throws IOException {
        String filename = "test.txt";
        String content = "Hello JBot!1";

        String writeResult = fileTool.writeFile(filename, content);
        assertThat(writeResult).contains("Successfully wrote");

        String readResult = fileTool.readFile(filename);
        assertThat(readResult).isEqualTo(content);
    }

    @Test
    void should_edit_file_successfully() throws IOException {
        String filename = "edit_test.txt";
        Files.writeString(workspaceDir.resolve(filename), "Line 1\nLine 2\nLine 3");

        String result = fileTool.editFile(filename, "Line 2", "Modified Line 2");
        assertThat(result).contains("Successfully edited");

        String updatedContent = Files.readString(workspaceDir.resolve(filename));
        assertThat(updatedContent).isEqualTo("Line 1\nModified Line 2\nLine 3");
    }

    @Test
    void should_fail_edit_if_not_found() throws IOException {
        String filename = "edit_fail.txt";
        Files.writeString(workspaceDir.resolve(filename), "Some content");

        String result = fileTool.editFile(filename, "Non-existent", "New");
        assertThat(result).contains("Error: oldText not found");
    }

    @Test
    void should_warn_if_edit_not_unique() throws IOException {
        String filename = "edit_multi.txt";
        Files.writeString(workspaceDir.resolve(filename), "duplicate\nduplicate");

        String result = fileTool.editFile(filename, "duplicate", "new");
        assertThat(result).contains("Warning: oldText appears multiple times");
    }

    @Test
    void should_list_directory() throws IOException {
        Files.createFile(workspaceDir.resolve("file1.txt"));
        Files.createDirectory(workspaceDir.resolve("dir1"));

        String result = fileTool.listDir(".");
        System.out.println(result);
        assertThat(result).contains("📄 file1.txt");
        assertThat(result).contains("📁 dir1");
    }

    @Test
    void should_prevent_access_outside_workspace() {
        ReflectionTestUtils.setField(fileTool, "restrictToWorkspace", true);
        // Try to access a path outside tempDir
        String result = fileTool.readFile("/etc/passwd");
        System.out.println(result);
        assertThat(result).contains("Error reading file: Access denied");
    }

    @Test
    void should_allow_access_if_not_restricted() {
        ReflectionTestUtils.setField(fileTool, "restrictToWorkspace", false);
        
        // This might fail because /etc/passwd might not exist or be readable on all systems,
        // but it shouldn't be a SecurityException from resolvePath.
        String result = fileTool.readFile("/non/existent/path");
        assertThat(result).contains("Error: File not found");
    }
}
