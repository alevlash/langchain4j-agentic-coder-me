package dev.dima.agenticcoder;

import dev.langchain4j.agentic.Agent;
import dev.langchain4j.agentic.observability.MonitoredAgent;
import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.V;

public interface CodingWorkflow extends MonitoredAgent {

    @Agent(description = "Executes a constrained coding action plan as a workflow",
            outputKey = "answer")
    String run(
            @MemoryId String sessionId,
            @V("request") String request,
            @V("editAuthorized") boolean editAuthorized);
}

