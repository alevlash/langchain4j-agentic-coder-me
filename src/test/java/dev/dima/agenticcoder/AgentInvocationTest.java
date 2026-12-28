package dev.dima.agenticcoder;

import dev.langchain4j.agentic.Agent;
import dev.langchain4j.agentic.AgenticServices;
import dev.langchain4j.service.V;
import dev.langchain4j.test.mock.MockChatModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

    public interface ExplorerWorkflow {
        @Agent
        String explore(@V("request") String request);
    }
}
