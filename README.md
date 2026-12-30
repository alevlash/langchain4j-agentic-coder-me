# LangChain4j Agentic Coder

A Java CLI coding assistant built on LangChain4j. It can inspect a selected
workspace, make focused edits, inspect Git state, and optionally run the
workspace's Maven or Gradle tests. Read [DESIGN.md](DESIGN.md) for the complete
architecture and security rationale.

## Requirements

- Java 21+
- Maven 3.6.3+
- An OpenAI API key in `OPENAI_API_KEY`

The assistant is read-only by default. Running project tests executes
repository-controlled build scripts and plugins, so enable that capability
explicitly with `--allow-tests` only for a workspace you trust.

## Run

```sh
export OPENAI_API_KEY=...
export OPENAI_MODEL=gpt-6.1-terra # optional; defaults to gpt-6.1-terra
mvn compile exec:java -Dexec.args="--workspace /path/to/project"
```

The assistant uses OpenAI's Responses API because GPT-6.1 Terra requires it
for tool calling.

To allow the verifier to run the workspace's test task:

```sh
mvn compile exec:java -Dexec.args="--workspace /path/to/project --allow-tests"
```

The supervisor is the default orchestrator. Use `/workflow <request>` to use
the workflow-based orchestrator, or `/supervisor <request>` to select the
supervisor explicitly. Prefix `/edit` to authorize workspace edits; for
example, `/workflow /edit Fix the null handling in Calculator`. `/ask` selects
read-only access explicitly. These command prefixes can be used in either
order. The read-only supervisor is built without edit tools, and the read-only
workflow never includes the editing step, so an ordinary question cannot
invoke workspace edits.

The workflow planner selects only `EXPLORE` or
`EXPLORE -> CHANGE -> VERIFY -> REVIEW_LOOP`. The workflow runs those stages
through LangChain4j sequence, conditional, and loop patterns; review/fix cycles
are bounded to three. The model still plans and performs the specialist work,
so this makes orchestration more constrained, not fully deterministic.

The same in-memory session is used for the lifetime of the CLI process. Chat
history and agent run state are not persisted across restarts yet.
After each valid request, the CLI writes an execution trace report to
`agent-report.html` in the directory where you started it. Open that file in a
browser to inspect the root and subagent execution. The report is overwritten
after each request and may contain prompts, responses, and tool details; treat
it as sensitive.

The verifier chooses only a fixed task (`./mvnw -q test`, `mvn -q test`,
`./gradlew test`, or `gradle test`) based on build files in the workspace.
it does not accept arbitrary command strings. `--allow-tests` opts in to
repository build code execution, and `/edit` is required before either
orchestrator can access workspace edit tools.

## Build and test

```sh
mvn test
```
