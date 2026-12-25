# EasyFlow Framework — Project Overview

## What is EasyFlow?

**EasyFlow Framework** is a lightweight multi-agent and execution-flow
SDK built on **Java 21 (virtual threads)** and **Spring Boot 3.4.3**,
with **Spring AI 1.0.x** for LLM integration. It is a Maven reactor of
focused artifacts you can pull in individually.

- **Group ID:** `com.easyflow`
- **Version:** `0.1.0` (released 2026-12-20)
- **Java Version:** 21 LTS+
- **Build Tool:** Maven (multi-module reactor)
- **Description:** Lightweight multi-agent and execution-flow framework
  using virtual threads

## Core Purpose

EasyFlow provides a node-based, flow-orchestrated programming model
where:

- **Nodes** represent individual steps with a typed `prep → exec → post`
  lifecycle (retries, timeout, backoff, circuit breaker).
- **Flows** orchestrate sequences of nodes with action-labelled
  transitions.
- **AgentNodes** integrate LLMs (via Spring AI `ChatClient`) into the
  flow; **ToolExecutorNode** dispatches the tools the model asks for.
- **AgentHarness** (`easyflow-harness`) bundles agent + tools +
  guardrails + autonomy + limits + budget + context policy + hooks into
  a single reusable, bounded reason-act runtime with structured
  `AgentResult`s.
- **Batch / Parallel variants** fan out over collections using virtual
  threads and structured concurrency.

## Published artifacts

| Module | Purpose |
|---|---|
| `easyflow-core` | Flow engine, nodes, context, controls (approval gate, pausable), idempotency, autonomy, audit, guardrails. |
| `easyflow-spring-ai` | `AgentNode`, `StreamingAgentNode`, `ToolExecutorNode`, `Planner`, hooks, context policies, memory bridge. |
| `easyflow-harness` | `AgentHarness` + `HarnessRuntime`: bounded reason-act loop with trajectory, stop reasons, cost roll-up, async runs. |
| `easyflow-test` | `ScriptedChatClient`, `FakeChatClient`, `RecordingAuditSink`, `FlowAssertions`. |
| `easyflow-spring-boot-starter` | Auto-config for core, harness, metric wiring, `HarnessRuntime` bean. |
| `easyflow-persistence-jdbc` | `JdbcFlowPersistence` over H2 / Postgres / MySQL. |
| `easyflow-eval` | Agent-scenario eval runner, judges, baselines, canned prompt-injection / PII-leak suites. |
| `easyflow-mcp` | Model Context Protocol tool adapter. |
| `easyflow-examples` | Reference flows: parental leave, market research, ReAct, multi-agent debate, RAG. |

## Key Dependencies

| Dependency | Purpose |
|---|---|
| Java 21 LTS+ (virtual threads) | Lightweight concurrency |
| Spring Boot 3.4.3 | Starter + auto-configuration |
| Spring AI 1.0.x milestone | `ChatClient`, `Message`, structured output |
| Micrometer 1.14.x | Metrics |
| OpenTelemetry API 1.44.x | Tracing |

## Repository layout

```
easyflow/
├── pom.xml                              # Reactor root
├── easyflow-core/                       # Flow engine
├── easyflow-spring-ai/                  # AgentNode, ToolExecutorNode, Planner
├── easyflow-harness/                    # AgentHarness + HarnessRuntime
├── easyflow-test/                       # ScriptedChatClient, FakeChatClient
├── easyflow-spring-boot-starter/        # Spring Boot auto-config
├── easyflow-persistence-jdbc/           # JDBC checkpoint store
├── easyflow-eval/                       # Agent evaluation
├── easyflow-mcp/                        # MCP tool adapter
├── easyflow-examples/                   # Reference flows + REST demo app
├── knowledge-base/                      # This documentation
├── CHANGELOG.md
├── CONTRIBUTING.md
├── RELEASING.md
└── ROADMAP.md
```

## Relationship to PocketFlow

[PocketFlow](https://github.com/the-pocket/PocketFlow) was the original
inspiration for the Node → Flow → Batch → Async pattern. EasyFlow has
since diverged substantially: static typing via Java generics
(`Node<P, E>`), structured concurrency in `ParallelBatchFlow`,
Spring Boot auto-configuration, and the agent + harness layers are
EasyFlow-specific.
