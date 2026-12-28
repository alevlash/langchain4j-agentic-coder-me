package dev.dima.agenticcoder;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

public final class WorkspaceEditTools {

    private static final long MAX_FILE_BYTES = 256 * 1024;
    private final Workspace workspace;

    public WorkspaceEditTools(Path workspaceRoot) throws IOException {
        this.workspace = new Workspace(workspaceRoot);
    }

    @Tool("Create a new UTF-8 text file inside the selected workspace. Existing files are never overwritten.")
    public String createFile(
            @P("Workspace-relative file path that does not already exist") String path,
            @P("Complete UTF-8 contents of the new file") String content) throws IOException {
        if (content == null) {
            throw new IOException("File content must not be null");
        }
        if (content.getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) {
            throw new IOException("New file exceeds the 256 KiB limit: " + path);
        }
        Path file = workspace.fileForWrite(path);
        Files.writeString(file, content, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        return "Created " + path + ". Review the workspace diff before accepting the change.";
    }

    @Tool("Replace one exact, unique text fragment in a workspace file. Use the existing file contents as the old text.")
    public String replaceText(
            @P("Workspace-relative file path") String path,
            @P("Exact non-empty text to replace; it must occur exactly once") String oldText,
            @P("Replacement text") String newText) throws IOException {
        if (oldText == null || oldText.isEmpty()) {
            throw new IOException("Old text must not be empty");
        }
        if (newText == null) {
            throw new IOException("Replacement text must not be null");
        }

        Path file = workspace.fileForWrite(path);
        String original = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
        if (original.getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) {
            throw new IOException("File exceeds the 256 KiB edit limit: " + path);
        }
        int occurrence = original.indexOf(oldText);
        if (occurrence < 0) {
            throw new IOException("Old text was not found in " + path);
        }
        if (original.indexOf(oldText, occurrence + oldText.length()) >= 0) {
            throw new IOException("Old text must match exactly one occurrence in " + path);
        }

        String updated = original.substring(0, occurrence) + newText
                + original.substring(occurrence + oldText.length());
        if (updated.getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) {
            throw new IOException("Updated file would exceed the 256 KiB edit limit: " + path);
        }
        writeAtomically(file, updated);
        return "Updated " + path + ". Review the workspace diff before accepting the change.";
    }

    private void writeAtomically(Path target, String content) throws IOException {
        Path temporary = target.resolveSibling("." + target.getFileName() + "." + UUID.randomUUID() + ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target,
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
