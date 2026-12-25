# EasyFlow SDK

[![Build](https://github.com/dmishra2022/easyflow-sdk/actions/workflows/ci.yml/badge.svg)](https://github.com/dmishra2022/easyflow-sdk/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/org.claridecsolution/easyflow-core)](https://central.sonatype.com/namespace/org.claridecsolution)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)

**EasyFlow** is a lightweight Java SDK for building agentic workflows as explicit
graphs of nodes. It gives you a typed `prep → exec → post` lifecycle,
action-labelled edges, virtual-thread batching, pause / resume with
checkpoints, human-in-the-loop gates, and first-class Spring AI agents and tools.

> **Status:** `0.1.x`. The API surface is still stabilising. See the
> [compatibility matrix](#compatibility) below.

```java
Flow flow = EasyFlow.flow()
    .start(thinkNode)
    .then(toolNode, "call_tool")
    .then(thinkNode, "return_to_agent")
    .build();

FlowContext<Object> shared = new FlowContext<>(null);
AgentContextAccess.set(shared, agentContext);
flow.run(shared);
```

Want a visual designer, approvals, audit and administration on top of this
engine? That is [EasyFlow Studio](https://claridecsolution.org/), a separate
product built on this SDK.

## Why EasyFlow?

- **Explicit graph, no magic.** Nodes have a typed lifecycle, flows are a
  tiny orchestration loop, and transitions are plain strings. Easy to debug,
  easy to test.
- **Agent-ready.** `AgentNode` wraps Spring AI `ChatClient`, `ToolExecutorNode`
  dispatches real tool calls (name + arguments), and `Planner` turns a goal
  into an executable flow.
- **Virtual threads.** `ParallelBatchNode` / `ParallelBatchFlow` fan out with
  Java 21 virtual threads, with no explicit `async`/`await`.
- **Resilient by default.** Retries, timeouts, exponential backoff with
  jitter, and an opt-in circuit breaker live on every `Node`.
- **Observable.** Every node run emits an OpenTelemetry span and a
  Micrometer timer/counter.
- **Pause / resume.** `PausableFlow` + `FlowPersistence` checkpoint at node
  boundaries so long-running agents survive restarts.

## Install

EasyFlow is published to Maven Central as a set of focused artifacts; pull in
only what you need.

```xml
<!-- Plain Java consumers: graph + resilience + observability, no Spring. -->
<dependency>
  <groupId>org.claridecsolution</groupId>
  <artifactId>easyflow-core</artifactId>
  <version>0.1.0</version>
</dependency>

<!-- Add this for AgentNode / ToolExecutorNode / Planner. -->
<dependency>
  <groupId>org.claridecsolution</groupId>
  <artifactId>easyflow-spring-ai</artifactId>
  <version>0.1.0</version>
</dependency>

<!-- Reusable bounded reason-act runtime (AgentHarness + HarnessRuntime). -->
<dependency>
  <groupId>org.claridecsolution</groupId>
  <artifactId>easyflow-harness</artifactId>
  <version>0.1.0</version>
</dependency>

<!-- Spring Boot consumers: auto-config + MeterRegistry wiring + HarnessRuntime bean. -->
<dependency>
  <groupId>org.claridecsolution</groupId>
  <artifactId>easyflow-spring-boot-starter</artifactId>
  <version>0.1.0</version>
</dependency>
```

Gradle:

```kotlin
implementation("org.claridecsolution:easyflow-core:0.1.0")
implementation("org.claridecsolution:easyflow-spring-ai:0.1.0")
```

Other artifacts: `easyflow-persistence-jdbc` (JDBC checkpoints),
`easyflow-test` (test kit), `easyflow-eval` (agent evaluation) and
`easyflow-mcp` (Model Context Protocol tools). Java packages are
`com.easyflow.*`.

Spring Boot users get auto-configuration (property-driven defaults,
`MeterRegistry` wiring) via the starter; disable it with
`easyflow.enabled=false`.

## Quickstart: ReAct agent on the harness

```java
import com.easyflow.agent.Tool;
import com.easyflow.harness.*;
import org.springframework.ai.chat.client.ChatClient;

public class ReactDemo {
  public static void run(ChatClient chatClient, Tool searchTool) {
    AgentHarness agent = AgentHarness.builder(chatClient)
        .name("react")
        .systemPrompt("You are a ReAct agent. Call tools when they help.")
        .tool(searchTool)
        .limits(Limits.defaults())
        .build();

    AgentResult result = agent.run("Who won the 2022 FIFA World Cup?");
    System.out.println(result.finalText());
    System.out.println("stop=" + result.stopReason()
        + " turns=" + result.usage().turns()
        + " cost=" + result.usage().costCents() + "c");
  }
}
```

The harness bundles `AgentNode` + `ToolExecutorNode` + guardrails +
autonomy + limits + budget + context policy + hooks + memory into one
reusable, immutable runtime. See
[`09-agent-harness.md`](knowledge-base/09-agent-harness.md) for the full
API tour, and [`MarketResearchAgent`](easyflow-examples/src/main/java/com/easyflow/examples/MarketResearchAgent.java)
for an orchestrator-with-sub-agents example.

### Low-level ReAct (no harness)

```java
import com.easyflow.EasyFlow;
import com.easyflow.agent.*;
import com.easyflow.core.*;
import org.springframework.ai.chat.client.ChatClient;

public class ReactDemoLowLevel {
  public static void run(ChatClient chatClient, Tool searchTool) throws Exception {
    AgentNode think  = new AgentNode(chatClient);
    ToolExecutorNode act = new ToolExecutorNode();

    Flow flow = EasyFlow.flow()
        .start(think)
        .then(act,   "call_tool")
        .then(think, "return_to_agent")
        .build();

    AgentContext agentContext = new AgentContext();
    agentContext.getAvailableTools().add(searchTool);

    FlowContext<Object> shared = new FlowContext<>(null);
    AgentContextAccess.set(shared, agentContext);
    flow.run(shared);
  }
}
```

## Core concepts

| Concept | Type | Purpose |
|---|---|---|
| Node | `com.easyflow.core.Node` | One step: `prep → exec → post` with retries/timeout/backoff/circuit-breaker |
| Flow | `com.easyflow.core.Flow` | Walks successor edges by action string (bounded by `setMaxSteps`) |
| DSL | `com.easyflow.EasyFlow` / `com.easyflow.dsl.FlowDSL` | Fluent `start / then` builder |
| Agent | `AgentNode`, `StreamingAgentNode`, `ToolExecutorNode`, `Tool`, `AgentContext` | ReAct loop + tool dispatch |
| Harness | `com.easyflow.harness.AgentHarness`, `HarnessRuntime`, `AgentResult`, `StopReason` | Bounded reason-act runtime with trajectory, cost, stop conditions, approvals, async runs |
| Planner | `com.easyflow.planner.Planner` | Natural-language goal → wired `Flow` |
| Control | `PausableFlow`, `ApprovalGateNode` | Pause/resume + human gate |
| Persistence | `FlowPersistence`, `InMemoryFlowPersistence`, `JdbcFlowPersistence` | Checkpoint storage SPI + JDBC impl |
| Guardrails | `GuardrailChain`, `PiiGuardrail` | Prompt / response / tool-arg / tool-result rewrites and blocks |
| Autonomy | `AutonomyPolicy`, `AutonomyApprovals` | OBSERVE / SUGGEST / ACT_WITH_APPROVAL / FULL_AUTONOMY |
| Idempotency | `IdempotentNode`, `Compensations` | Saga-style compensation on failure |
| Memory | `MemoryStore`, `MemoryStoreBridge` | Per-session history hydration |
| Batch | `BatchNode`, `BatchFlow`, `ParallelBatchNode`, `ParallelBatchFlow` | Fan-out across items (virtual threads) |
| Eval | `com.easyflow.eval.agent.AgentScenario`, `Expectations`, `AgentEvalRunner`, `HarnessAgentUnderTest` | Scenario-based agent eval with pass@k, judges, baselines |

### Transitions

Nodes return a routing string from `post()` (e.g. `"default"`, `"call_tool"`,
`"approved"`). Flows pick the matching successor:

```java
agentA.next(agentB, "default");
agentA.next(gate,   "needs_review");
```

Edge actions are plain strings so you can route on any domain-specific label.

### Typed shared context

Replace the magic `"agentContext"` string with a typed accessor:

```java
AgentContextAccess.set(shared, agentContext);
AgentContext ctx = AgentContextAccess.get(shared);
```

Or define your own `FlowContextKey<T>` constants per attribute.

## Spring Boot integration

Auto-configuration is on by default when EasyFlow is on the classpath. Opt out:

```yaml
easyflow:
  enabled: false
  default-max-retries: 3
  default-timeout-ms: 5000
  default-max-steps: 10000         # flow step cap (0 = no bound)
  harness:
    enabled: true                  # auto-wires HarnessRuntime + metric hook
    rollback-on-error: true
    default-budget-cents: 0        # 0 = no default budget
    default-limits:
      max-turns: 8
      max-tool-calls: 40
      max-consecutive-tool-errors: 3
      timeout: 2m
      max-delegation-depth: 3
```

The auto-configuration also binds the application's `MeterRegistry` into
EasyFlow's metrics bridge; no extra wiring required.

## Observability

- **Metrics:** `easyflow.node.executions.total` and
  `easyflow.node.duration.seconds` tagged by `node`.
- **Tracing:** OpenTelemetry span `easyflow.node.<name>` per execution with
  attributes `easyflow.node.name` and `easyflow.node.action`.

Configure your preferred exporter (OTLP, Jaeger, Prometheus) in the host
application; EasyFlow uses the ambient `GlobalOpenTelemetry` tracer and the
Spring-managed `MeterRegistry` when available.

## Building from source

```bash
mvn -B -ntp verify
```

JDK 21 or newer and Maven 3.9+. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Compatibility

| EasyFlow | Java | Spring Boot | Spring AI |
|---|---|---|---|
| 0.1.x | 21 LTS+ | 3.4.x | 1.0.x |

See [`CHANGELOG.md`](CHANGELOG.md) for breaking changes.

## Documentation

- [Knowledge base](knowledge-base/README.md): architecture, core concepts,
  the agent system, concurrency and extension guides.
- [Examples](easyflow-examples): parental leave, market research
  orchestrator, ReAct, debate and RAG flows.
- [Website docs](https://claridecsolution.org/docs/).

## License

[Apache License 2.0](LICENSE). See [NOTICE](NOTICE).
