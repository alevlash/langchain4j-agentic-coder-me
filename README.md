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

Enter read-only questions at the prompt; use `/ask <request>` explicitly if
desired. To authorize edits for a request, use `/edit <request>`. The read-only
supervisor is built without edit or test tools, so an ordinary question cannot
invoke them. The same in-memory session is used for the lifetime of the CLI
process. Chat history and agent run state are not persisted across restarts yet.
After each valid request, the CLI writes an execution trace report to
`agent-report.html` in the directory where you started it. Open that file in a
browser to inspect the root and subagent execution. The report is overwritten
after each request and may contain prompts, responses, and tool details; treat
it as sensitive.

The verifier chooses only a fixed task (`./mvnw -q test`, `mvn -q test`,
`./gradlew test`, or `gradle test`) based on build files in the workspace.
It does not accept arbitrary command strings. `--allow-tests` opts in to
repository build code execution, and `/edit` is required before the supervisor
can access workspace edit tools.

## Build and test

```sh
mvn test
```
