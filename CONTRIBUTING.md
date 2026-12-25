# Contributing to EasyFlow

Thanks for your interest in EasyFlow. This document is the shortest
possible version of how to make a successful contribution.

## Prerequisites

- JDK **21** or newer (Temurin / Zulu / Corretto all fine).
- Maven **3.9+**.

## Build and test

The project is a Maven reactor:

```bash
mvn -B -ntp verify
```

This compiles all modules, runs unit tests, and attaches sources /
Javadoc JARs locally.

To iterate on a single module:

```bash
mvn -pl easyflow-core -am verify
```

## Project layout

| Module | Scope |
|---|---|
| [`easyflow-core`](easyflow-core) | `Node`, `Flow`, DSL, control, persistence, resilience, observability, guardrails, autonomy, idempotency, audit, memory SPI. No Spring dependency. |
| [`easyflow-spring-ai`](easyflow-spring-ai) | `AgentNode`, `StreamingAgentNode`, `ToolExecutorNode`, `AgentHook` / `ContextPolicy` / `ToolDefinitions`, `Planner`. Depends on provider-agnostic Spring AI. |
| [`easyflow-harness`](easyflow-harness) | `AgentHarness` + `HarnessRuntime`: reusable bounded reason-act runtime with trajectory, stop reasons, cost roll-up, async runs, pause-at-approval. |
| [`easyflow-test`](easyflow-test) | `ScriptedChatClient`, `FakeChatClient`, `RecordingAuditSink`, `FlowAssertions`. |
| [`easyflow-spring-boot-starter`](easyflow-spring-boot-starter) | Auto-configuration for core and harness, property binding, `MeterRegistry` wiring, `HarnessRuntime` bean. |
| [`easyflow-persistence-jdbc`](easyflow-persistence-jdbc) | `JdbcFlowPersistence` over H2 / Postgres / MySQL. |
| [`easyflow-eval`](easyflow-eval) | Legacy + agent-scenario eval runners, judges, baselines, canned suites. |
| [`easyflow-mcp`](easyflow-mcp) | Model Context Protocol tool adapter. |
| [`easyflow-examples`](easyflow-examples) | Reference flows (parental leave, market research orchestrator, ReAct, debate, RAG). Not published. |

## Coding guidelines

- **Keep public API small and typed.** Prefer `FlowContextKey<T>` over
  magic strings. New public types need Javadoc with a short usage snippet.
- **Core stays Spring-free.** The `easyflow-core` module must not depend
  on any Spring artifact. Agent / planner code lives in
  `easyflow-spring-ai`.
- **Harness depends on core + spring-ai; nothing above it depends back
  down.** Don't introduce a reverse dependency from `spring-ai` to
  `harness`.
- **Prefer the harness for new agents.** Hand-wired `AgentNode` +
  `ToolExecutorNode` flows still work, but new reference code and
  examples should use `AgentHarness` so every control (guardrails,
  autonomy, limits, budget) applies uniformly.
- **No preview features.** EasyFlow targets Java 21 LTS without
  `--enable-preview`.
- **Backwards compatibility.** During `0.x`, breaking changes are
  allowed but must land with a CHANGELOG entry explaining the migration.

## Testing

- Every bug fix needs a regression test.
- Every new public type / method needs at least one test that exercises
  it end-to-end (via `flow.run(...)` where applicable).
- Integration tests that drive the LLM use `Mockito` deep stubs on
  `ChatClient`; see `ReactLoopEndToEndTest` for the pattern.

## Issues and pull requests

Bug reports, questions and ideas are welcome as GitHub issues.

This repository is published from the maintainer's tree. Pull requests are
reviewed here; accepted changes are applied by the maintainer and appear in
the next published commit, with credit in `CHANGELOG.md`.

1. Fork the repo and branch off `main`.
2. Keep PRs small and focused. Separate refactors from behaviour
   changes.
3. Add a one-line entry under `[Unreleased]` in `CHANGELOG.md`.
4. CI must be green on JDK 21 and JDK 25.

## Licensing of contributions

Contributions are accepted under the Apache License 2.0, as section 5 of
that licence describes.

## Security

Please report vulnerabilities privately to info@claridecsolution.com rather
than in a public issue.
