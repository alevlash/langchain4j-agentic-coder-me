package dev.dima.agenticcoder;

import dev.langchain4j.agent.tool.Tool;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

public final class GitInspectionTools {

    private final Workspace workspace;

    public GitInspectionTools(Path workspaceRoot) throws IOException {
        this.workspace = new Workspace(workspaceRoot);
    }

    @Tool("Show the selected workspace's short Git status. This is read-only.")
    public String gitStatus() throws IOException, InterruptedException {
        if (!isGitRepository()) {
            return "Git status unavailable: the selected workspace is not a Git repository.";
        }
        return runGit(List.of("git", "status", "--short", "--branch"));
    }

    @Tool("Show the current unstaged Git diff. This is read-only.")
    public String gitDiff() throws IOException, InterruptedException {
        if (!isGitRepository()) {
            return "Git diff unavailable: the selected workspace is not a Git repository.";
        }
        return runGit(List.of("git", "diff", "--"));
    }

    private boolean isGitRepository() {
        return java.nio.file.Files.exists(workspace.root().resolve(".git"));
    }

    private String runGit(List<String> command) throws IOException, InterruptedException {
        ProcessRunner.Result result = ProcessRunner.run(
                new ProcessBuilder(command).directory(workspace.root().toFile()), Duration.ofSeconds(15));
        if (result.timedOut()) {
            throw new IOException("Git inspection timed out");
        }
        if (result.exitCode() != 0) {
            throw new IOException("Git inspection failed (exit " + result.exitCode() + "): " + result.output());
        }
        return result.output().isBlank() ? "(no output)" : result.output();
    }
}
