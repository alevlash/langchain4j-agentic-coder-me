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
    private static final int REVIEW_LOOP_MAX_ITERATIONS = 3;
    private static final String DEFAULT_MODEL_NAME = "gpt-6.1-terra";

    private final CodingSession readOnlySession;
    private final CodingSession editingSession;
    private final AgentMonitor readOnlyMonitor;
    private final AgentMonitor editingMonitor;
    private final CodingWorkflow readOnlyWorkflow;
    private final CodingWorkflow editingWorkflow;
    private final AgentMonitor readOnlyWorkflowMonitor;
    private final AgentMonitor editingWorkflowMonitor;

    public CodingAssistant(Path workspace, boolean allowTests) throws IOException {
        this(workspace, allowTests, createModel());
    }

    CodingAssistant(Path workspace, boolean allowTests, ChatModel model) throws IOException {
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
        ActionPlanner planner = AgenticServices.agentBuilder(ActionPlanner.class)
                .chatModel(model)
                .build();
        WorkflowResponder responder = AgenticServices.agentBuilder(WorkflowResponder.class)
                .chatModel(model)
                .build();
        ExplorationResponder explorationResponder = AgenticServices.agentBuilder(ExplorationResponder.class)
                .chatModel(model)
                .build();
        ChangeReviewer reviewer = AgenticServices.agentBuilder(ChangeReviewer.class)
                .chatModel(model)
                .tools(readTools, gitTools)
                .maxToolCallingRoundTrips(4)
                .build();
        ReviewFixAgent reviewFixAgent = AgenticServices.agentBuilder(ReviewFixAgent.class)
                .chatModel(model)
                .tools(readTools, editTools)
                .activationCondition("review findings require a change", scope ->
                        scope.readState("review_feedback", "").startsWith("NEEDS_CHANGES"))
                .maxToolCallingRoundTrips(CHANGE_AGENT_MAX_TOOL_CALLING_ROUND_TRIPS)
                .build();

        Map<Object, ChatMemory> memories = new ConcurrentHashMap<>();
        ChatMemoryProvider memoryProvider = memoryId ->
                memories.computeIfAbsent(memoryId, ignored -> MessageWindowChatMemory.withMaxMessages(30));

        this.readOnlySession = AgenticServices.supervisorBuilder(CodingSession.class)
                .chatModel(model)
                .chatMemoryProvider(memoryProvider)
                .subAgents(explorer)
                .maxAgentsInvocations(8)
                .outputKey("answer")
                .build();
        this.readOnlyMonitor = readOnlySession.agentMonitor();

        this.editingSession = AgenticServices.supervisorBuilder(CodingSession.class)
                .chatModel(model)
                .chatMemoryProvider(memoryProvider)
                .subAgents(explorer, changeAgent, verifier)
                .maxAgentsInvocations(12)
                .outputKey("answer")
                .build();
        this.editingMonitor = editingSession.agentMonitor();

        var explorationStep = AgenticServices.conditionalBuilder()
                .subAgents(WorkflowPlan::validateAndExplore, explorer)
                .build();
        this.readOnlyWorkflow = AgenticServices.sequenceBuilder(CodingWorkflow.class)
                .subAgents(planner, explorationStep, explorationResponder)
                .outputKey("answer")
                .build();
        this.readOnlyWorkflowMonitor = readOnlyWorkflow.agentMonitor();

        var implementationStep = AgenticServices.conditionalBuilder()
                .subAgents(WorkflowPlan::requiresImplementation, changeAgent)
                .build();
        var reviewLoop = AgenticServices.loopBuilder(ReviewCycle.class)
                .subAgents(verifier, reviewer, reviewFixAgent)
                .maxIterations(REVIEW_LOOP_MAX_ITERATIONS)
                .exitCondition("review is approved", WorkflowPlan::reviewApproved)
                .testExitAtLoopEnd(true)
                .activationCondition("a change was made", scope -> scope.hasState("change_summary"))
                .outputKey("review_cycle_result")
                .build();
        var finalResponse = AgenticServices.conditionalBuilder()
                .subAgents(scope -> WorkflowPlan.parse(scope.readState("action_plan", ""))
                        == WorkflowPlan.EXPLORE, explorationResponder)
                .subAgents(scope -> WorkflowPlan.parse(scope.readState("action_plan", ""))
                        == WorkflowPlan.IMPLEMENT, responder)
                .build();
        this.editingWorkflow = AgenticServices.sequenceBuilder(CodingWorkflow.class)
                .subAgents(planner, explorationStep, implementationStep, reviewLoop, finalResponse)
                .outputKey("answer")
                .build();
        this.editingWorkflowMonitor = editingWorkflow.agentMonitor();
    }

    public String respond(
            String sessionId, String request, boolean allowEdits, OrchestrationMode orchestrationMode) {
        if (orchestrationMode == OrchestrationMode.WORKFLOW) {
            return (allowEdits ? editingWorkflow : readOnlyWorkflow)
                    .run(sessionId, request, allowEdits);
        }
        return (allowEdits ? editingSession : readOnlySession).run(sessionId, request);
    }

    public AgentMonitor monitor(boolean editingSession, OrchestrationMode orchestrationMode) {
        if (orchestrationMode == OrchestrationMode.WORKFLOW) {
            return editingSession ? this.editingWorkflowMonitor : this.readOnlyWorkflowMonitor;
        }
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
