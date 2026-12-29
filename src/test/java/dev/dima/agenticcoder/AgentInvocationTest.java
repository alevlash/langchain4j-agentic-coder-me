package dev.dima.agenticcoder;

import dev.langchain4j.agentic.Agent;
import dev.langchain4j.agentic.AgenticServices;
import dev.langchain4j.agentic.observability.HtmlReportGenerator;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiResponsesChatModel;
import dev.langchain4j.service.V;
import dev.langchain4j.test.mock.MockChatModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentInvocationTest {

    @TempDir
    Path workspace;

    @Test
    void invokesExplorerAsAWorkflowAgentAndCallsListFilesTool() throws Exception {
        Files.writeString(workspace.resolve("README.txt"), "workspace fixture");
        MockChatModel model = MockChatModel.thatCallsTool("listFiles", Map.of())
                .thenResponds("The workspace contains README.txt.");
        CodebaseExplorer explorer = AgenticServices.agentBuilder(CodebaseExplorer.class)
                .chatModel(model)
                .tools(new WorkspaceReadTools(workspace))
                .build();

        ExplorerWorkflow workflow = AgenticServices.sequenceBuilder(ExplorerWorkflow.class)
                .subAgents(explorer)
                .outputKey("findings")
                .build();

        assertEquals("The workspace contains README.txt.", workflow.explore("list files"));
    }

    @Test
    void rootCodingSessionProvidesAnInheritedMonitor() throws Exception {
        MockChatModel model = MockChatModel.thatCallsTool("listFiles", Map.of())
                .thenResponds("The workspace contains README.txt.");
        CodebaseExplorer explorer = AgenticServices.agentBuilder(CodebaseExplorer.class)
                .chatModel(model)
                .tools(new WorkspaceReadTools(workspace))
                .build();

        CodingSession session = AgenticServices.supervisorBuilder(CodingSession.class)
                .chatModel(model)
                .subAgents(explorer)
                .maxAgentsInvocations(8)
                .outputKey("answer")
                .build();

        assertNotNull(session.agentMonitor());
        assertTrue(session.agentMonitor().inheritedBySubagents());

        Path report = workspace.resolve("agent-report.html");
        HtmlReportGenerator.generateReport(session.agentMonitor(), report);

        assertTrue(Files.size(report) > 0);
        assertTrue(Files.readString(report).contains("LangChain4j Agentic System Report"));
    }

    @Test
    void changeAgentCanCompleteAcrossOneHundredModelResponses() throws Exception {
        MockChatModel model = MockChatModel.thatCallsTool("listFiles", Map.of());
        for (int i = 1; i < 99; i++) {
            model.thenCallsTool("listFiles", Map.of());
        }
        model.thenResponds("Completed after one hundred model responses.");

        ChangeAgent changeAgent = CodingAssistant.buildChangeAgent(
                model, new WorkspaceReadTools(workspace), new WorkspaceEditTools(workspace));

        assertEquals(
                "Completed after one hundred model responses.",
                changeAgent.implement("Make the requested change.", "The workspace was inspected."));
    }

    @Test
    void defaultsToCurrentReplacementForGpt5Mini() {
        assertEquals("gpt-6.1-terra", CodingAssistant.configuredModelName(Map.of()));
    }

    @Test
    void respectsOpenAiModelOverride() {
        assertEquals("custom-model", CodingAssistant.configuredModelName(Map.of("OPENAI_MODEL", "custom-model")));
    }

    @Test
    void buildsResponsesApiModelForTerraToolCalling() {
        ChatModel model = CodingAssistant.buildModel("test-api-key", "gpt-6.1-terra");

        assertInstanceOf(OpenAiResponsesChatModel.class, model);
    }

    public interface ExplorerWorkflow {
        @Agent
        String explore(@V("request") String request);
    }
}
