package dev.dima.agenticcoder;

import dev.langchain4j.agentic.agent.AgentInvocationException;
import dev.langchain4j.agentic.observability.HtmlReportGenerator;
import dev.langchain4j.test.mock.MockChatModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrchestrationTest {

    @TempDir
    Path workspace;

    @Test
    void parsesWorkflowAndEditPrefixesInEitherOrder() {
        assertEquals(
                new RequestCommand("Fix the bug", true, OrchestrationMode.WORKFLOW),
                RequestCommand.parse("/edit /workflow Fix the bug"));
        assertEquals(
                new RequestCommand("Explain the code", false, OrchestrationMode.WORKFLOW),
                RequestCommand.parse("/workflow /ask Explain the code"));
    }

    @Test
    void defaultsToReadOnlySupervisor() {
        assertEquals(
                new RequestCommand("Explain the code", false, OrchestrationMode.SUPERVISOR),
                RequestCommand.parse("Explain the code"));
    }

    @Test
    void rejectsConflictingOrEmptyCommands() {
        assertThrows(IllegalArgumentException.class,
                () -> RequestCommand.parse("/workflow /supervisor Explain this"));
        assertThrows(IllegalArgumentException.class,
                () -> RequestCommand.parse("/edit /ask Fix this"));
        assertThrows(IllegalArgumentException.class,
                () -> RequestCommand.parse("/workflow"));
    }

    @Test
    void readOnlyWorkflowRunsPlannerExplorerAndResponderInSequence() throws Exception {
        MockChatModel model = MockChatModel.thatResponds("EXPLORE")
                .thenResponds("Relevant evidence from the workspace.")
                .thenResponds("Here is the explanation.");
        CodingAssistant assistant = new CodingAssistant(workspace, false, model);

        assertEquals("Here is the explanation.",
                assistant.respond("session", "Explain the project", false, OrchestrationMode.WORKFLOW));
        assertEquals(3, model.requests().size());
        var monitor = assistant.monitor(false, OrchestrationMode.WORKFLOW);
        assertNotNull(monitor);
        Path report = workspace.resolve("workflow-report.html");
        HtmlReportGenerator.generateReport(monitor, report);
        String reportContent = Files.readString(report);
        assertTrue(reportContent.contains("ActionPlanner"));
        assertTrue(reportContent.contains("CodebaseExplorer"));
    }

    @Test
    void workflowRejectsAnUnsupportedPlanBeforeExploring() throws Exception {
        MockChatModel model = MockChatModel.thatResponds("EXPLORE, THEN MAYBE EDIT");
        CodingAssistant assistant = new CodingAssistant(workspace, false, model);

        AgentInvocationException error = assertThrows(AgentInvocationException.class,
                () -> assistant.respond("session", "Explain the project", false, OrchestrationMode.WORKFLOW));

        assertTrue(rootCause(error).getMessage().contains("unsupported action sequence"));
        assertEquals(1, model.requests().size());
    }

    @Test
    void workflowCannotExecuteAnEditPlanWithoutEditAuthorization() throws Exception {
        MockChatModel model = MockChatModel.thatResponds("EXPLORE -> CHANGE -> VERIFY -> REVIEW_LOOP");
        CodingAssistant assistant = new CodingAssistant(workspace, false, model);

        AgentInvocationException error = assertThrows(AgentInvocationException.class,
                () -> assistant.respond("session", "Fix the bug", false, OrchestrationMode.WORKFLOW));

        assertTrue(rootCause(error).getMessage().contains("editing authorization"));
        assertEquals(1, model.requests().size());
    }

    @Test
    void workflowRunsBoundedReviewAndFixBeforeReporting() throws Exception {
        MockChatModel model = MockChatModel.thatResponds("EXPLORE -> CHANGE -> VERIFY -> REVIEW_LOOP")
                .thenResponds("Relevant repository findings.")
                .thenResponds("Implemented the requested change.")
                .thenResponds("Tests passed.")
                .thenResponds("NEEDS_CHANGES\nHandle the empty input case.")
                .thenResponds("Handled the empty input case.")
                .thenResponds("Tests pass after the revision.")
                .thenResponds("APPROVED\nNo actionable issues remain.")
                .thenResponds("Implementation verified and approved.");
        CodingAssistant assistant = new CodingAssistant(workspace, true, model);

        assertEquals("Implementation verified and approved.",
                assistant.respond("session", "Fix empty input handling", true, OrchestrationMode.WORKFLOW));
        assertEquals(9, model.requests().size());
        assertTrue(model.requests().get(5).messages().toString().contains("NEEDS_CHANGES"));
        assertNotNull(assistant.monitor(true, OrchestrationMode.WORKFLOW));
    }

    private static Throwable rootCause(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }
}
