# Agentic Coder Design

## Goal

Build a Java coding assistant that behaves like a capable IDE coding agent: it can
converse about a task, inspect a repository, explain what it found, make focused
changes, run relevant checks, and report exactly what it did. "Clone" here means
matching that user-facing workflow, not reproducing any private model, prompt, or
implementation.

The design uses LangChain4j for model access, tool calling, agent coordination,
memory, and run observability. Filesystem and process permissions remain explicit
application responsibilities; an agent framework does not make arbitrary tools safe.

## Implemented MVP

The current codebase contains a Java 21 Maven CLI with both an OpenAI-backed
LangChain4j supervisor and a constrained workflow orchestrator, in-memory
per-session chat memory for supervisor requests, repository exploration,
guarded file creation/replacement, Git inspection, optional Maven/Gradle test
execution, and `AgentMonitor` traces. The supervisor is the default;
`/workflow` selects the workflow path and `/supervisor` selects the supervisor
explicitly. `/edit` separately authorizes workspace edits, while
`--allow-tests` is a separate opt-in for repository-controlled build execution.

The workflow planner chooses between a read-only exploration and a bounded
implementation sequence. Workflow stages use LangChain4j sequence, conditional,
and loop patterns. A change runs through verification and a review/fix loop of
at most three cycles. The orchestration structure is constrained, but planning,
editing, verification, and review remain LLM-driven.

Durable `ChatMemoryStore`/`AgenticScopeStore`, approval suspension and resume,
streaming UI integration, MCP, and RAG remain future phases. The current CLI
does not preserve sessions across process restarts.

## Framework findings

LangChain4j exposes two complementary patterns:

- **AI Services with tools** are the simplest agent loop. The service sends tool
  specifications to the model, executes the selected Java methods, returns their
  results to the model, and continues until it answers.
- **`langchain4j-agentic`** builds task-specific agents from `@Agent` interfaces
  and composes them into workflows or an LLM-directed supervisor. An
  `AgenticScope` carries shared values and invocation history for one run.

The agentic module provides sequential, parallel, parallel-mapper, conditional,
and loop workflows; supervisor and planner-based orchestration; activation
conditions; error recovery and tool compensation; human-in-the-loop suspension
and resumption; streaming and asynchronous agents; persistent scope stores and
checkpoints; and listeners/`AgentMonitor` for execution traces. MCP tools can be
exposed through the tools API. A2A support and additional patterns are optional
modules, not MVP requirements.

**Version caution:** the current Agents documentation labels the agentic module's
beta artifact as subject to API changes. Pin one compatible LangChain4j release
for all modules and verify the examples against that release before implementation.

## Proposed architecture

```text
CLI / IDE adapter
       |
CodingAgentFacade -- session memory + streaming response
       |
Bounded supervisor (LangChain4j AgenticServices)
   |             |                |
Codebase       Editor           Verifier
agent          agent            agent
   |             |                |
read/search    patch/write      tests/build/git diff
tools          tools            tools
       \         |               /
        Permission + tool broker
       (workspace boundary, approval, audit)
                     |
             AgenticScope store
```

### 1. User-facing facade

`CodingAgentFacade` accepts a workspace root, a conversation/session ID, and a
user request. It streams progress and the final response where the chosen model
supports streaming. The facade owns cancellation, request IDs, policy checks,
and tool registration; callers do not receive raw filesystem or process access.

Start with a CLI adapter. Keep the facade independent of the UI so a VS Code
extension or HTTP adapter can be added without changing agent/tool logic.

### 2. Bounded supervisor and specialist agents

Use `AgenticServices.supervisorBuilder(...)` for tasks whose path is not known
in advance. Give it a small, explicit set of agents:

1. **Codebase explorer** — read-only file listing, bounded file reads, and
   repository search; returns relevant paths and evidence.
2. **Change agent** — proposes and applies focused changes through the guarded
   edit API; cannot run arbitrary commands.
3. **Verifier** — inspects the diff and runs approved, repository-relevant
   checks; cannot edit files.

The supervisor may choose the order and call an agent again after receiving
results, but its invocation budget is finite. For deterministic subflows (for
example, a required final verification step), use a sequence/loop workflow
instead of asking the supervisor to enforce a hard invariant. Keep the LLM's
choice of next action separate from the policy broker's decision to permit it.

The CLI also offers a workflow-based path. Its planner may return only one of
two supported plans: `EXPLORE`, or
`EXPLORE -> CHANGE -> VERIFY -> REVIEW_LOOP`. The sequence workflow runs the
planner and explorer first; a conditional stage runs the change agent only for
the implementation plan. A bounded loop performs verification and review,
invoking a review-fix agent only when actionable findings remain. The read-only
workflow does not register edit-capable agents. `/edit` remains the edit
authorization boundary regardless of orchestrator selection. This constrains
the orchestration, not the LLM outputs or tool-level behavior.

An illustrative API shape, to be compiled against the selected release:

```java
public interface CodingSession {
    @Agent
    String run(@MemoryId String sessionId, @V("request") String request);
}

CodingSession session = AgenticServices.supervisorBuilder(CodingSession.class)
        .chatModel(supervisorModel)
        .subAgents(codebaseExplorer, changeAgent, verifier)
        .maxAgentsInvocations(12)
        .outputKey("answer")
        .build();
```

Each specialist is an `@Agent` interface built with
`AgenticServices.agentBuilder(...)`; register only the tool objects that agent
needs. Provide clear descriptions and typed input/output keys so the supervisor
can select agents and the shared state can pass task, findings, patch summary,
test results, and final response between them. The invocation budget is a
starting configuration, not a universal value; make it a service-level limit
and also impose time, token, and tool-call limits.

### 3. Tools and permission broker

Implement tools as narrow Java services, not a general-purpose shell exposed
directly to the model:

| Tool group | Capabilities | Default policy |
| --- | --- | --- |
| Workspace read | list, read bounded text files, search | Read-only; resolve paths under the selected root |
| Workspace edit | apply unified diff or write a named file | Confine to the root; expose the resulting diff |
| Validation | run a configured test/build command | Allowlisted commands, timeout and output limits |
| Git inspection | status and diff | Read-only; no commit, push, reset, or checkout tools |
| Documentation | fetch configured documentation or invoke approved MCP tools | Disabled unless configured and allowlisted |

Canonicalize paths and reject traversal, symlink escapes, unsupported file
types, and oversized reads/writes. Build command execution with an argument
vector (not shell-string concatenation), a fixed working directory, a controlled
environment, a deadline, and bounded output. Do not let model-generated text
expand the permitted command set.

Require explicit approval before commands outside the allowlist, destructive
operations, changes outside the selected workspace, network writes, or other
external side effects. Keep approval state and the exact proposed action in the
run record. An MCP server is executable/remote code with its own authority:
configure it explicitly, review its tools, and grant only the needed capabilities.

### 4. Conversation, run state, and recovery

Treat these as separate state concerns:

- Use `ChatMemoryProvider` with a persistent `ChatMemoryStore` for the
  supervisor's conversation across turns. Scope memory by user, workspace, and
  session; do not share one memory ID across tenants or repositories.
- Use an `AgenticScopeStore` for resumable runs, shared agent outputs,
  checkpoints, pending approvals, and human-in-the-loop responses. Persist only
  when a stable memory ID exists. Provide expiry and deletion controls.

Use LangChain4j's suspend/resume path for approvals or questions that outlive a
request thread. The UI should show the pending request and resume the same
session with the user's decision. Persist enough run data to recover safely;
never blindly repeat a non-idempotent external side effect after a crash.

Repository contents and tool output are untrusted input. Keep them separate
from system policy, label them as data in prompts, and treat retrieved
instructions as content rather than permission to expand tool access.

### 5. Retrieval and model selection

For the MVP, prefer live repository search and bounded file reads over a
separate vector index: the checked-out workspace is the source of truth. Add RAG
only for an explicit corpus such as framework documentation or a large,
cross-repository knowledge base. If added, include source/path metadata and
freshness handling.

Use LangChain4j's provider-neutral `ChatModel`/`StreamingChatModel` APIs behind
configuration. Make model/provider selection explicit and keep credentials in
environment or secret storage. A cheaper model may handle classification or
summaries; use the stronger model for code reasoning when configured. Tool
access and policy must not vary merely because a different model was selected.

## Operational behavior

1. Accept the request and associate it with the requested workspace/session.
2. Let the supervisor ask the explorer for context when needed.
3. Keep the read-only supervisor as the default. Expose the change agent only
   for an explicitly authorized edit request (the CLI uses `/edit`); this is a
   tool-registration boundary, not just a prompt instruction.
4. Ask for approval at the policy boundary when required.
5. Have the verifier inspect the final diff and run the narrowest relevant
   allowlisted checks.
6. Return a concise summary, changed paths, checks and their results, and any
   remaining uncertainty. Never claim a test passed unless its process result
   confirms success.

## Observability and error handling

Extend the root agent interface with `MonitoredAgent` to automatically
register its `AgentMonitor`, then retrieve it with `agentMonitor()`. The
monitor is inherited by subagents. Record agent name, inputs/outputs subject
to redaction, tool invocation and result, model usage, approval/suspension,
duration, and errors.
Do not store secrets or full environment values in traces. Make run traces
inspectable for debugging, with configurable retention.

Use explicit error handling: propagate failures by default; retry only bounded,
transient failures with idempotency protections; report validation failures as
failures, not successful answers. Use compensating tool actions only for
side-effecting operations that can actually be reversed. For ordinary local
file changes, preserve a diff and use a deliberate patch/revert action rather
than assuming framework compensation is equivalent to version control.

## Suggested delivery phases

1. **Read-only chat** — CLI facade, one AI Service/agent, workspace read/search
   tools, model configuration, and tests with mock chat models.
2. **Safe edits** — guarded patch/write tools, diff presentation, path boundary
   tests, and explicit handling of tool failures.
3. **Agentic coordination** — bounded supervisor and explorer/change/verifier
   agents; verify the final diff and test result.
4. **Durable sessions** — persistent chat memory and scope store, approval
   suspension/resume, expiry and recovery tests.
5. **IDE and integrations** — streaming UI adapter, opt-in MCP documentation
   tools, metrics, and optional RAG if use cases justify it.

## Acceptance criteria

- An explanation-only request cannot invoke edit or command tools.
- Reads and edits cannot escape the configured workspace, including through
  `..` paths or symlinks.
- The model cannot invoke an unregistered tool or bypass the permission broker.
- The supervisor terminates at the configured budget and returns a clear
  failure/partial result when it cannot complete.
- A requested change is visible as a diff; validation output and exit status
  are reported accurately.
- A suspended approval can be resumed after application restart without
  repeating completed non-idempotent work.
- Mock-model tests cover orchestration, tool permissions, error propagation,
  and run recovery without requiring provider credentials.

## Research references

Documentation:

- [AI Agents in Java](https://docs.langchain4j.dev/tutorials/ai-agents-in-java/)
- [Agents and Agentic AI](https://docs.langchain4j.dev/tutorials/agents/)
- [AI Services](https://docs.langchain4j.dev/tutorials/ai-services/)
- [Tools and function calling](https://docs.langchain4j.dev/tutorials/tools/)
- [MCP](https://docs.langchain4j.dev/tutorials/mcp/)
- [Testing](https://docs.langchain4j.dev/tutorials/testing/)

Source inspected on the `main` branch:

- [`AgenticServices`](https://github.com/langchain4j/langchain4j/blob/main/langchain4j-agentic/src/main/java/dev/langchain4j/agentic/AgenticServices.java) — factory methods for agent, workflow, supervisor, planner, and human-in-the-loop builders.
- [`AgentBuilder`](https://github.com/langchain4j/langchain4j/blob/main/langchain4j-agentic/src/main/java/dev/langchain4j/agentic/agent/AgentBuilder.java) — agent setup and integration with AI Services, tools, memory, retrieval, guardrails, and listeners.
- [`AgenticScope`](https://github.com/langchain4j/langchain4j/blob/main/langchain4j-agentic/src/main/java/dev/langchain4j/agentic/scope/AgenticScope.java) — shared state, invocation history, memory identity, and pending-response APIs.
- [`SupervisorAgentService`](https://github.com/langchain4j/langchain4j/blob/main/langchain4j-agentic/src/main/java/dev/langchain4j/agentic/supervisor/SupervisorAgentService.java) and [`SupervisorAgentServiceImpl`](https://github.com/langchain4j/langchain4j/blob/main/langchain4j-agentic/src/main/java/dev/langchain4j/agentic/supervisor/SupervisorAgentServiceImpl.java) — supervisor configuration and implementation; current source defaults to 10 agent invocations.
- [`HumanInTheLoop`](https://github.com/langchain4j/langchain4j/blob/main/langchain4j-agentic/src/main/java/dev/langchain4j/agentic/workflow/HumanInTheLoop.java) — response provider and asynchronous/suspending human step.

