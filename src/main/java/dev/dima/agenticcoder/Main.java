package dev.dima.agenticcoder;

import dev.langchain4j.agentic.observability.HtmlReportGenerator;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

public final class Main {

    private Main() {}

    public static void main(String[] args) throws IOException {
        Options options = Options.parse(args);
        if (options.help()) {
            System.out.println(Options.usage());
            return;
        }

        CodingAssistant assistant = new CodingAssistant(options.workspace(), options.allowTests());
        String sessionId = UUID.randomUUID().toString();
        System.out.println("LangChain4j Agentic Coder");
        System.out.println("Workspace: " + options.workspace().toRealPath());
        System.out.println("Test execution: " + (options.allowTests() ? "enabled" : "disabled"));
        System.out.println("Supervisor orchestration by default. Use /workflow <request> to select workflows.");
        System.out.println("Read-only by default. Use /edit <request> to authorize workspace edits.");
        Path reportPath = Path.of("agent-report.html").toAbsolutePath();
        System.out.println("Agent execution report: " + reportPath + " (updated after each request)");
        System.out.println("Type 'exit' or press Ctrl-D to quit.");

        try (BufferedReader input = new BufferedReader(new InputStreamReader(System.in))) {
            while (true) {
                System.out.print("\n> ");
                String request = input.readLine();
                if (request == null || request.trim().equalsIgnoreCase("exit")) {
                    return;
                }
                if (request.isBlank()) {
                    continue;
                }
                RequestCommand command;
                try {
                    command = RequestCommand.parse(request);
                } catch (IllegalArgumentException e) {
                    System.err.println(e.getMessage());
                    continue;
                }
                try {
                    System.out.println(assistant.respond(sessionId, command.request(),
                            command.allowEdits(), command.orchestrationMode()));
                } catch (RuntimeException e) {
                    System.err.println("Request failed: " + e.getMessage());
                    Throwable rootCause = rootCause(e);
                    if (rootCause != e) {
                        System.err.println("Cause: " + rootCause.getClass().getSimpleName()
                                + (rootCause.getMessage() == null ? "" : ": " + rootCause.getMessage()));
                    }
                } finally {
                    try {
                        String report = HtmlReportGenerator.generateReport(
                                assistant.monitor(command.allowEdits(), command.orchestrationMode()), sessionId);
                        Files.writeString(reportPath, report);
                    } catch (IOException e) {
                        System.err.println("Failed to write agent execution report to "
                                + reportPath + ": " + e.getMessage());
                    }
                }
            }
        }
    }

    private record Options(Path workspace, boolean allowTests, boolean help) {

        static Options parse(String[] args) {
            Path workspace = Path.of(".");
            boolean allowTests = false;
            boolean help = false;
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--workspace" -> {
                        if (++i >= args.length) {
                            throw new IllegalArgumentException("--workspace requires a path");
                        }
                        workspace = Path.of(args[i]);
                    }
                    case "--allow-tests" -> allowTests = true;
                    case "--help", "-h" -> help = true;
                    default -> throw new IllegalArgumentException("Unknown option: " + args[i] + "\n" + usage());
                }
            }
            return new Options(workspace, allowTests, help);
        }

        static String usage() {
            return """
                    Start with: mvn compile exec:java -Dexec.args="--workspace PATH"
                      --workspace PATH   Repository root (default: current directory)
                      --allow-tests      Allow Maven/Gradle tests to execute repository build code
                      /workflow <request>    Use the constrained LangChain4j workflow orchestration
                      /supervisor <request>  Use the supervisor orchestration (default)
                      /edit <request>    Allow workspace edit tools for this request
                      /ask <request>     Explicitly use read-only tools
                      --help             Show this help
                    """;
        }
    }

    private static Throwable rootCause(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }
}
