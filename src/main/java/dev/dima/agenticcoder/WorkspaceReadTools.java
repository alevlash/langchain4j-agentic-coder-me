package dev.dima.agenticcoder;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class WorkspaceReadTools {

    private static final long MAX_FILE_BYTES = 128 * 1024;
    private static final int MAX_LIST_RESULTS = 200;
    private static final int MAX_SEARCH_RESULTS = 50;
    private static final int MAX_FILES_SCANNED = 500;
    private static final List<String> IGNORED_DIRECTORIES =
            List.of(".git", ".idea", ".gradle", "target", "build", "node_modules");

    private final Workspace workspace;

    public WorkspaceReadTools(Path workspaceRoot) throws IOException {
        this.workspace = new Workspace(workspaceRoot);
    }

    @Tool("List up to 200 repository files, excluding generated and dependency directories.")
    public String listFiles() throws IOException {
        List<String> paths = new ArrayList<>();
        for (Path path : repositoryFiles(MAX_LIST_RESULTS)) {
            paths.add(workspace.root().relativize(path).toString());
        }
        return paths.isEmpty() ? "(no files found)" : String.join("\n", paths);
    }

    @Tool("Read a UTF-8 text file inside the selected workspace. Files are limited to 128 KiB.")
    public String readFile(@P("Workspace-relative file path") String path) throws IOException {
        Path file = workspace.existingFile(path);
        long size = Files.size(file);
        if (size > MAX_FILE_BYTES) {
            throw new IOException("File exceeds the 128 KiB read limit: " + path);
        }
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    @Tool("Search repository text files for a literal, case-insensitive string. Returns at most 50 matches.")
    public String searchText(@P("Literal text to search for") String query) throws IOException {
        if (query == null || query.isBlank()) {
            throw new IOException("Search query must not be blank");
        }
        String needle = query.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        int scanned = 0;
        for (Path path : repositoryFiles(MAX_FILES_SCANNED)) {
            if (Files.size(path) > MAX_FILE_BYTES) {
                continue;
            }
            scanned++;
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (line.toLowerCase(Locale.ROOT).contains(needle)) {
                    String snippet = line.length() > 400 ? line.substring(0, 400) + "..." : line;
                    matches.add("%s:%d: %s".formatted(
                            workspace.root().relativize(path), i + 1, snippet));
                    if (matches.size() >= MAX_SEARCH_RESULTS) {
                        return String.join("\n", matches);
                    }
                }
            }
        }
        return matches.isEmpty()
                ? "No matches found (scanned " + scanned + " files)."
                : String.join("\n", matches);
    }

    Workspace workspace() {
        return workspace;
    }

    private List<Path> repositoryFiles(int limit) throws IOException {
        List<Path> files = new ArrayList<>();
        Files.walkFileTree(workspace.root(), java.util.Set.of(), 12, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                if (!directory.equals(workspace.root())
                        && IGNORED_DIRECTORIES.contains(directory.getFileName().toString())) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (attributes.isRegularFile() && !Files.isSymbolicLink(file)) {
                    files.add(file);
                    if (files.size() >= limit) {
                        return FileVisitResult.TERMINATE;
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return files;
    }
}
