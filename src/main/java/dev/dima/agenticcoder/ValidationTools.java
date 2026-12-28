package dev.dima.agenticcoder;

import dev.langchain4j.agent.tool.Tool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

public final class ValidationTools {

    private static final Duration TIMEOUT = Duration.ofMinutes(5);

    private final Workspace workspace;
    private final boolean executionAllowed;

    public ValidationTools(Path workspaceRoot, boolean executionAllowed) throws IOException {
        this.workspace = new Workspace(workspaceRoot);
        this.executionAllowed = executionAllowed;
    }

    @Tool("Run the workspace's Maven or Gradle test task. This executes repository build code and may modify generated files.")
    public String runTests() throws IOException, InterruptedException {
        if (!executionAllowed) {
            throw new IllegalStateException(
                    "Test execution is disabled. Restart the CLI with --allow-tests for a trusted workspace.");
        }

        List<String> command = testCommand();
        ProcessRunner.Result result = ProcessRunner.run(
                new ProcessBuilder(command).directory(workspace.root().toFile()), TIMEOUT);
        return "Command: " + String.join(" ", command)
                + "\nTimed out: " + result.timedOut()
                + "\nExit code: " + result.exitCode()
                + "\nOutput:\n" + result.output();
    }

    private List<String> testCommand() throws IOException {
        Path root = workspace.root();
        if (Files.isRegularFile(root.resolve("pom.xml"))) {
            if (Files.isRegularFile(root.resolve("mvnw")) && Files.isExecutable(root.resolve("mvnw"))) {
                return List.of("./mvnw", "-q", "test");
            }
            if (commandAvailable("mvn")) {
                return List.of("mvn", "-q", "test");
            }
        }
        if (Files.isRegularFile(root.resolve("build.gradle"))
                || Files.isRegularFile(root.resolve("build.gradle.kts"))) {
            if (Files.isRegularFile(root.resolve("gradlew")) && Files.isExecutable(root.resolve("gradlew"))) {
                return List.of("./gradlew", "test");
            }
            if (commandAvailable("gradle")) {
                return List.of("gradle", "test");
            }
        }
        throw new IOException("No runnable Maven or Gradle test task was found in the workspace");
    }

    private boolean commandAvailable(String command) {
        String path = System.getenv("PATH");
        if (path == null) {
            return false;
        }
        for (String directory : path.split(java.io.File.pathSeparator)) {
            if (Files.isExecutable(Path.of(directory).resolve(command))) {
                return true;
            }
        }
        return false;
    }
}
