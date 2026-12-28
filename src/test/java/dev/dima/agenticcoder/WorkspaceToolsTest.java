package dev.dima.agenticcoder;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceToolsTest {

    @TempDir
    Path tempDir;

    @Test
    void readAndReplaceOperateOnWorkspaceFiles() throws IOException {
        Path source = tempDir.resolve("Example.java");
        Files.writeString(source, "class Example { int value = 1; }\n");

        WorkspaceReadTools reader = new WorkspaceReadTools(tempDir);
        WorkspaceEditTools editor = new WorkspaceEditTools(tempDir);
        assertTrue(reader.readFile("Example.java").contains("value = 1"));

        editor.replaceText("Example.java", "value = 1", "value = 2");

        assertTrue(Files.readString(source).contains("value = 2"));
    }

    @Test
    void rejectsTraversalAndAbsolutePaths() throws IOException {
        WorkspaceReadTools reader = new WorkspaceReadTools(tempDir);
        WorkspaceEditTools editor = new WorkspaceEditTools(tempDir);
        Path outside = tempDir.getParent().resolve("outside.txt");
        Files.writeString(outside, "secret");
        try {
            assertThrows(IOException.class, () -> reader.readFile("../outside.txt"));
            assertThrows(IOException.class,
                    () -> editor.replaceText(outside.toString(), "secret", "changed"));
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void rejectsWritesThroughSymlinks() throws IOException {
        Path outside = tempDir.getParent().resolve("outside.txt");
        Files.writeString(outside, "secret");
        Path link = tempDir.resolve("linked.txt");
        try {
            Files.createSymbolicLink(link, outside);
            WorkspaceEditTools editor = new WorkspaceEditTools(tempDir);
            assertThrows(IOException.class, () -> editor.replaceText("linked.txt", "secret", "changed"));
            assertEquals("secret", Files.readString(outside));
        } finally {
            Files.deleteIfExists(link);
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void searchDoesNotReadFilesOutsideWorkspaceThroughSymlinks() throws IOException {
        Path outside = tempDir.getParent().resolve("outside-search.txt");
        Files.writeString(outside, "private-outside-marker");
        Path link = tempDir.resolve("outside-link.txt");
        try {
            Files.createSymbolicLink(link, outside);
            WorkspaceReadTools reader = new WorkspaceReadTools(tempDir);

            assertThrows(IOException.class, () -> reader.readFile("outside-link.txt"));
            assertTrue(reader.searchText("private-outside-marker").startsWith("No matches found"));
            assertTrue(!reader.listFiles().contains("outside-link.txt"));
        } finally {
            Files.deleteIfExists(link);
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void createsNewFileWithoutOverwritingExistingFiles() throws IOException {
        WorkspaceEditTools editor = new WorkspaceEditTools(tempDir);
        editor.createFile("New.java", "class New {}\n");
        assertEquals("class New {}\n", Files.readString(tempDir.resolve("New.java")));

        assertThrows(IOException.class, () -> editor.createFile("New.java", "class Different {}\n"));
        assertEquals("class New {}\n", Files.readString(tempDir.resolve("New.java")));
    }

    @Test
    void requiresAnUnambiguousReplacement() throws IOException {
        Files.writeString(tempDir.resolve("duplicate.txt"), "same same");
        WorkspaceEditTools editor = new WorkspaceEditTools(tempDir);

        assertThrows(IOException.class,
                () -> editor.replaceText("duplicate.txt", "same", "other"));
    }

    @Test
    void testExecutionIsDisabledUnlessExplicitlyEnabled() throws IOException {
        ValidationTools tools = new ValidationTools(tempDir, false);

        assertThrows(IllegalStateException.class, tools::runTests);
    }
}
