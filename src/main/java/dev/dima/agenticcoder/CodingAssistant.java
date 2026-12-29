package dev.dima.agenticcoder;

import dev.langchain4j.agentic.AgenticServices;
import dev.langchain4j.agentic.observability.AgentMonitor;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiResponsesChatModel;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class CodingAssistant {

    private static final int CHANGE_AGENT_MAX_TOOL_CALLING_ROUND_TRIPS = 100;
    private static final String DEFAULT_MODEL_NAME = "gpt-6.1-terra";

    private final CodingSession readOnlySession;
    private final CodingSession editingSession;
    private final AgentMonitor readOnlyMonitor;
    private final AgentMonitor editingMonitor;

    public CodingAssistant(Path workspace, boolean allowTests) throws IOException {
        ChatModel model = createModel();
        WorkspaceReadTools readTools = new WorkspaceReadTools(workspace);
        WorkspaceEditTools editTools = new WorkspaceEditTools(workspace);
        GitInspectionTools gitTools = new GitInspectionTools(workspace);

        CodebaseExplorer explorer = AgenticServices.agentBuilder(CodebaseExplorer.class)
                .chatModel(model)
                .tools(readTools)
                .maxToolCallingRoundTrips(4)
                .build();

        ChangeAgent changeAgent = buildChangeAgent(model, readTools, editTools);

        ChangeVerifier verifier = buildVerifier(model, workspace, readTools, gitTools, allowTests);

        Map<Object, ChatMemory> memories = new ConcurrentHashMap<>();
        ChatMemoryProvider memoryProvider = memoryId ->
                memories.computeIfAbsent(memoryId, ignored -> MessageWindowChatMemory.withMaxMessages(30));

        this.readOnlyMonitor = new AgentMonitor();
        this.readOnlySession = AgenticServices.supervisorBuilder(CodingSession.class)
                .chatModel(model)
                .chatMemoryProvider(memoryProvider)
                .subAgents(explorer)
                .maxAgentsInvocations(8)
                .outputKey("answer")
                .listener(readOnlyMonitor)
                .build();

        this.editingMonitor = new AgentMonitor();
        this.editingSession = AgenticServices.supervisorBuilder(CodingSession.class)
                .chatModel(model)
                .chatMemoryProvider(memoryProvider)
                .subAgents(explorer, changeAgent, verifier)
                .maxAgentsInvocations(12)
                .outputKey("answer")
                .listener(editingMonitor)
                .build();
    }

    public String respond(String sessionId, String request, boolean allowEdits) {
        return (allowEdits ? editingSession : readOnlySession).run(sessionId, request);
    }

    public AgentMonitor monitor(boolean editingSession) {
        return editingSession ? this.editingMonitor : this.readOnlyMonitor;
    }

    private static ChangeVerifier buildVerifier(
            ChatModel model,
            Path workspace,
            WorkspaceReadTools readTools,
            GitInspectionTools gitTools,
            boolean allowTests) throws IOException {
        var builder = AgenticServices.agentBuilder(ChangeVerifier.class)
                .chatModel(model)
                .activationCondition("a change has been made", scope -> scope.hasState("change_summary"))
                .maxToolCallingRoundTrips(5);
        if (allowTests) {
            builder.tools(readTools, gitTools, new ValidationTools(workspace, true));
        } else {
            builder.tools(readTools, gitTools);
        }
        return builder.build();
    }

    static ChangeAgent buildChangeAgent(
            ChatModel model, WorkspaceReadTools readTools, WorkspaceEditTools editTools) {
        return AgenticServices.agentBuilder(ChangeAgent.class)
                .chatModel(model)
                .tools(readTools, editTools)
                .activationCondition("repository findings are available", scope -> scope.hasState("findings"))
                .maxToolCallingRoundTrips(CHANGE_AGENT_MAX_TOOL_CALLING_ROUND_TRIPS)
                .build();
    }

    static String configuredModelName(Map<String, String> environment) {
        return environment.getOrDefault("OPENAI_MODEL", DEFAULT_MODEL_NAME);
    }

    static ChatModel buildModel(String apiKey, String modelName) {
        return OpenAiResponsesChatModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)
                .build();
    }

    private static ChatModel createModel() {
        String apiKey = System.getenv("OPENAI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("Set OPENAI_API_KEY before starting the assistant.");
        }
        String modelName = configuredModelName(System.getenv());
        return buildModel(apiKey, modelName);
    }
}
