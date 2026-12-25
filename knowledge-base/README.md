# EasyFlow Framework — Knowledge Base (internal)

Internal design notes for the **EasyFlow Framework** — a lightweight
multi-agent and execution-flow library on virtual threads, Java 21+,
Spring Boot 3.4.x, Spring AI 1.0.x milestone.

User-facing documentation lives in the root [README.md](../README.md).

## Knowledge-base files

| File | Description |
|---|---|
| `01-overview.md` | Project overview, purpose, dependencies, reactor layout |
| `02-architecture.md` | Modules, packages, class hierarchy, design principles |
| `03-core-concepts.md` | Node lifecycle, Flow, BatchNode, AgentContext, Tool |
| `04-agent-system.md` | `AgentNode`, `ToolExecutorNode`, hooks, context policy, guardrails |
| `05-concurrency-model.md` | Virtual threads, `ParallelBatchNode`, `ParallelBatchFlow` |
| `06-extension-guide.md` | How to create custom nodes, flows, tools, agents |
| `07-pocketflow-comparison.md` | Mapping between PocketFlow.py and EasyFlow Java |
| `08-quick-reference.md` | Cheat sheet: Maven commands, class table, common patterns |
| `09-agent-harness.md` | `AgentHarness`, `HarnessRuntime`, eval harness, Spring Boot auto-config (0.5) |

## Published modules

The reactor at `pom.xml` ships ten modules; the responsibility of each:

| Module | Highlights |
|---|---|
| `easyflow-core` | `Node`, `Flow`, `FlowContext`, `FlowContextKeys`, batch + parallel variants, guardrails, autonomy, idempotency, audit, approval gate, pausable flow, memory SPI, resilience, metrics bridge. |
| `easyflow-spring-ai` | `AgentNode`, `StreamingAgentNode`, `ToolExecutorNode`, `Tool`, `AgentContext`, `MemoryStoreBridge`, `AgentHook` / `ContextPolicy` / `ToolDefinitions` SPIs, `Planner`. |
| `easyflow-harness` | `AgentHarness`, `AgentRequest`, `AgentResult`, `StopReason`, `Trajectory`, `Usage`, `Limits`, `Budget`, `StopCondition`, `MemoryOptions`, `ApprovalHandler`, composition surface (`asNode` / `asTool` / `asSkill`), `HarnessRuntime`, `AgentRun`, `TrajectoryAssertions`. |
| `easyflow-test` | `ScriptedChatClient`, `FakeChatClient`, `RecordingAuditSink`, `FlowAssertions`. |
| `easyflow-spring-boot-starter` | `EasyFlowAutoConfiguration`, `EasyFlowHarnessAutoConfiguration`, `EasyFlowProperties`, `AgentHarnessCustomizer`, `NodeDefaults`, `HarnessMetricsHook`. |
| `easyflow-persistence-jdbc` | `JdbcFlowPersistence` over H2 / Postgres / MySQL. |
| `easyflow-eval` | Legacy `EvalCase` / `EvalSuite` / `EvalRunner` plus `com.easyflow.eval.agent.*` — `AgentScenario`, `Expectations`, `Judge` / `ScriptedJudge` / `LlmJudge`, `AgentEvalRunner`, `HarnessAgentUnderTest`, `AgentEvalReport`, `EvalBaseline`, `AgentEvalTests`. |
| `easyflow-mcp` | Model Context Protocol tool adapter. |
| `easyflow-examples` | Reference flows: parental leave (full REST demo), market research orchestrator, ReAct, multi-agent debate, RAG. |

## Build and test

```bash
mvn clean verify
```

Requires JDK 21+. Spring AI milestones require the Spring milestone
repository (declared in [pom.xml](../pom.xml)).

## Notes

- `knowledge-base/` is internal documentation; the user-facing docs are
  in the root `README.md`, `CHANGELOG.md`, `ROADMAP.md`, `CONTRIBUTING.md`
  and per-module javadoc.
- `FlowDefinition` serialisation today round-trips graph *metadata*
  only; a `FlowLoader` SPI that rebuilds executable `Node` instances is
  tracked for 0.4.
- Prefer the `AgentHarness` (0.5) over hand-wired `AgentNode` +
  `ToolExecutorNode` for new agents — see
  [09-agent-harness.md](09-agent-harness.md).
