package dev.dima.agenticcoder;

import dev.langchain4j.agentic.Agent;
import dev.langchain4j.service.V;

public interface ReviewCycle {

    @Agent(description = "Verifies and reviews a change, fixing findings for at most three cycles",
            outputKey = "review_cycle_result")
    String review(
            @V("request") String request,
            @V("findings") String findings,
            @V("change_summary") String changeSummary);
}
