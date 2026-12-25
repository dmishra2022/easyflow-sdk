# EasyFlow Framework — Architecture

## Reactor layout

EasyFlow is a Maven multi-module reactor. Every published artifact has a
narrow responsibility; applications depend only on the modules they
need.

```
easyflow/
├── easyflow-core/               # Flow engine, nodes, context, controls
├── easyflow-spring-ai/          # AgentNode, ToolExecutorNode, Planner
├── easyflow-harness/            # AgentHarness + HarnessRuntime
├── easyflow-test/               # Scripted ChatClient, fake audit sink
├── easyflow-spring-boot-starter # Auto-config for core + harness
├── easyflow-persistence-jdbc/   # JdbcFlowPersistence (H2/Postgres/MySQL)
├── easyflow-eval/               # Agent-scenario evaluation runner
├── easyflow-mcp/                # MCP tool adapter
└── easyflow-examples/           # Reference flows + REST demo
```

## Package layout (per module)

```
easyflow-core
└── com.easyflow
    ├── core/               # Node, Flow, FlowContext, FlowContextKey(s),
    │                         BatchFlow, BatchNode, ParallelBatchFlow,
    │                         ParallelBatchNode, ScopedContexts
    ├── dsl/                # FlowDSL (fluent builder)
    ├── control/            # PausableFlow, ApprovalGateNode
    ├── persistence/        # FlowPersistence, InMemoryFlowPersistence,
    │                         FlowCheckpoint, FlowState
    ├── serialization/      # FlowDefinition (graph metadata only)
    ├── guardrail/          # Guardrail, GuardrailChain, PiiGuardrail
    ├── autonomy/           # AutonomyPolicy, AutonomyApprovals
    ├── budget/             # Budget, CostEstimator, BudgetExceededException
    ├── audit/              # AuditSink(s), AuditEvent
    ├── idempotency/        # IdempotentNode, Compensations
    ├── memory/             # MemoryStore SPI, InMemoryMemoryStore
    ├── tool/               # ToolInvocationContext
    ├── resilience/         # CircuitBreaker
    ├── observability/      # Metrics + tracing bridges
    └── exception/          # Typed EasyFlowException hierarchy

easyflow-spring-ai
└── com.easyflow
    ├── agent/              # AgentNode, StreamingAgentNode,
    │                         ToolExecutorNode, Tool, AgentContext,
    │                         AgentContextAccess, MemoryStoreBridge,
    │                         ToolDefinitions, ToolRegistrationMode
    ├── agent.hook/         # AgentHook, AgentHooks, ToolCallDecision,
    │                         ModelCallContext, ToolCallContext
    ├── agent.context/      # ContextPolicy, TokenCounter
    └── planner/            # Planner, PlanParser, PlanStep, FlowPlan

easyflow-harness
└── com.easyflow.harness
    ├── AgentHarness, AgentRequest, AgentResult, StopReason,
    │ Trajectory, Usage, Budget, Limits, MemoryOptions, StopCondition,
    │ ApprovalHandler, HarnessAgentNode, HarnessAgentTool, HarnessSkill
    ├── runtime/            # HarnessRuntime, AgentRun, AgentRunStatus,
    │                         AgentRunEvent, AgentRunListener,
    │                         CancelAndTimeoutHook, RuntimeEventHook,
    │                         TranscriptCodec, PausedRun
    └── testing/            # TrajectoryAssertions
```

## Class hierarchy

```
Node<P, E>                                           (core, abstract)
├── Flow                                             (extends Node<..>)
│   ├── BatchFlow
│   │   └── ParallelBatchFlow
│   └── PausableFlow                                 (control)
├── BatchNode<P, E>
│   └── ParallelBatchNode
├── IdempotentNode                                   (idempotency)
├── ApprovalGateNode                                 (control)
├── AgentNode                 (easyflow-spring-ai)
│   └── StreamingAgentNode
├── ToolExecutorNode          (easyflow-spring-ai)
├── HarnessAgentNode          (easyflow-harness; wraps an AgentHarness)
└── (user subclasses …)
```

`AgentHarness` is not a `Node` — it's an immutable runtime that **builds
and runs** a per-run `Node` graph internally. `HarnessAgentNode` adapts a
harness back into a `Node` so it can be embedded in a surrounding
`Flow`.

## Core design principles

### 1. Prep → exec → post lifecycle

Every `Node` follows a three-phase execution model:

| Phase | Method | Responsibility |
|---|---|---|
| **Prep** | `prep(shared)` | Extract / prepare input from shared context |
| **Exec** | `exec(prepRes)` | Core business logic (abstract) |
| **Post** | `post(shared, prepRes, execRes)` | Return the routing action string |

`Node._exec()` wraps `exec` with configurable retries
(`maxRetries`, `waitDelayMs`, optional `useExponentialBackoff`,
optional `CircuitBreaker`).

### 2. Node chaining (successor graph)

Nodes are linked via `next(node, action)`:

```java
nodeA.next(nodeB, "success");
nodeA.next(nodeC, "failure");
```

`Flow` reads `post()`'s return value and routes on the matching
successor. Unknown actions mean "end of flow". `Flow.setMaxSteps(int)`
bounds the walk (default 10,000) and throws
`FlowStepLimitExceededException` if a graph loops.

### 3. Typed shared context

All nodes in a flow share a `FlowContext<T>` holding typed
`FlowContextKey<V>` slots and a free-form attribute map. Well-known keys
live on `FlowContextKeys` (`ACTOR_ID`, `ACTOR_SCOPES`, `TENANT_ID`,
`CORRELATION_ID`, `CASE_ID`, `SESSION_ID`, `FLOW_ID`, `LOCALE`,
`BUDGET_CENTS`, `COST_SPENT_CENTS`, `AGENT_TURNS`, …). Prefer the typed
keys to raw attribute strings.

### 4. Virtual-thread concurrency

Java 21 virtual threads power:

- `ParallelBatchNode` — concurrent item processing.
- `ParallelBatchFlow` — concurrent subflow execution via
  `StructuredTaskScope.ShutdownOnFailure`.
- `HarnessRuntime` — submits every run on a virtual-thread executor.

This avoids platform-thread exhaustion under high concurrency without
`async`/`await`.

### 5. Immutable harness configuration, per-run state

An `AgentHarness` is immutable and safely reusable across concurrent
runs. Each `run(...)` builds a fresh `AgentNode` + `ToolExecutorNode` +
`AgentContext` + `FlowContext`, because node params and successor maps
are mutable and would otherwise race.

### 6. Fail with meaning

Typed exceptions carry semantics callers can `switch` on:
`AgentTurnLimitException`, `ToolCallLimitException`,
`BudgetExceededException`, `GuardrailViolationException`,
`AutonomyViolationException`, `ToolExecutionException`,
`FlowStepLimitExceededException`,
`com.easyflow.harness.runtime.CancellationException`. The harness maps
every one to a `StopReason` so callers do not need to catch them.
