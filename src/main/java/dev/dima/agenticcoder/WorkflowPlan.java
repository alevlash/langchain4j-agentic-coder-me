package dev.dima.agenticcoder;

import dev.langchain4j.agentic.scope.AgenticScope;

enum WorkflowPlan {
    EXPLORE("EXPLORE"),
    IMPLEMENT("EXPLORE -> CHANGE -> VERIFY -> REVIEW_LOOP");

    private final String actions;

    WorkflowPlan(String actions) {
        this.actions = actions;
    }

    static WorkflowPlan parse(String value) {
        for (WorkflowPlan plan : values()) {
            if (plan.actions.equals(value == null ? null : value.trim())) {
                return plan;
            }
        }
        throw new IllegalStateException("Workflow planner returned an unsupported action sequence: " + value);
    }

    static boolean validateAndExplore(AgenticScope scope) {
        WorkflowPlan plan = parse(scope.readState("action_plan", ""));
        if (plan == IMPLEMENT && !scope.readState("editAuthorized", false)) {
            throw new IllegalStateException(
                    "The workflow plan requires editing authorization. Retry the request with /edit.");
        }
        return true;
    }

    static boolean requiresImplementation(AgenticScope scope) {
        return parse(scope.readState("action_plan", "")) == IMPLEMENT;
    }

    static boolean reviewApproved(AgenticScope scope) {
        String feedback = scope.readState("review_feedback", "");
        if (feedback.startsWith("APPROVED")) {
            return true;
        }
        if (feedback.startsWith("NEEDS_CHANGES")) {
            return false;
        }
        throw new IllegalStateException("Reviewer returned an invalid status: " + feedback);
    }
}
