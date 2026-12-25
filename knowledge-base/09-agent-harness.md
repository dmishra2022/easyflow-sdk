# EasyFlow Framework — Agent Harness (0.5)

## Overview

The **agent harness** (`com.easyflow.harness.AgentHarness` in the
`easyflow-harness` module) is EasyFlow's reusable, bounded reason-act
runtime. It wires `AgentNode`, `ToolExecutorNode`, guardrails, autonomy,
cost budget, context policy, hooks and memory into a single immutable
object you build once and run many times, and it returns a structured
`AgentResult` with a stop reason, trajectory and usage snapshot.

> **Module:** `easyflow-harness`
> **Depends on:** `easyflow-core`, `easyflow-spring-ai`
> **Status:** `0.5.x` (stable API; new flows should start here)

## Why the harness?

Before the harness, every agent re-implemented the same wiring: build an
`AgentNode`, build a `ToolExecutorNode`, wire `"call_tool"` /
`"return_to_agent"` edges, seed `AgentContext`, remember to pass
`FlowContextKeys.ACTOR_ID` through, decide what counts as "done", hope
nothing loops. The harness takes that boilerplate and hides it behind a
builder:

```java
AgentHarness leave = AgentHarness.builder(chatClient)
    .name("leave-assistant")
    .systemPrompt(SYSTEM_PROMPT)
    .tools(profileTool, policyTool, eligibilityTool, draftTool)
    .guardrails(new GuardrailChain().add(new PiiGuardrail()))
    .autonomy(AutonomyPolicy.actWithApproval(List.of("update_hris_leave")))
    .budget(Budget.cents(50, CostEstimator.flat(0.3, 0.6)))
    .limits(Limits.builder()
        .maxTurns(8).maxToolCalls(20).timeout(Duration.ofMinutes(2))
        .build())
    .stopWhen(StopCondition.toolCalled("create_hr_case"))
    .build();

AgentResult result = leave.run(
    AgentRequest.of(text)
        .actor("emp-1", scopes).tenant("acme").session("s-1")
        .build());
```

Everything the pre-harness setup used to configure with scattered node
setters, context keys, global statics and raw string attributes is now
expressed once on the builder and applied uniformly to every per-run
node graph the harness constructs.

## Types

| Type | Purpose |
|---|---|
| `AgentHarness` | The reusable, immutable agent definition. Built via `AgentHarness.builder(ChatClient)`. |
| `AgentRequest` | One run's input: user turn, identity (actor + scopes), tenant, correlation, case, session, budget override, trusted / untrusted attributes. |
| `AgentResult` | One run's outcome: final text, `StopReason`, `Trajectory`, `Usage` (tokens + cost cents), duration, flow id, transcript, error. |
| `StopReason` | Why the run exited: `COMPLETED`, `STOP_CONDITION`, `MAX_TURNS`, `MAX_TOOL_CALLS`, `TOOL_ERRORS`, `BUDGET`, `GUARDRAIL_BLOCK`, `AUTONOMY_BLOCK`, `NEEDS_APPROVAL`, `TIMEOUT`, `CANCELLED`, `ERROR`. |
| `Trajectory` | Ordered `TurnRecord`s, each with a `ModelCallRecord` and its `ToolCallRecord`s. |
| `Usage` | `turns`, `toolCalls`, `promptTokens`, `completionTokens`, `totalTokens`, `costCents`. |
| `Limits` | `maxTurns`, `maxToolCalls`, `maxConsecutiveToolErrors`, `timeout`, `maxDelegationDepth`. |
| `Budget` | Cents cap + `CostEstimator`; harness checks before every model call. |
| `StopCondition` | `NEVER`, `toolCalled(name)`, `textMatches(regex)`, `toolResponded(name)`, `custom(predicate)`, `or(...)`. |
| `MemoryOptions` | `none()` or `of(MemoryStore, window)` — hydrated at run start, persisted at end. |
| `ApprovalHandler` | `autoApprove()`, `denyAll()`, `pauseForHuman()` — called when a destructive tool fires under `ACT_WITH_APPROVAL`. |

## Stop reasons

Every `AgentResult.stopReason()` falls into one of these buckets. The
harness guarantees the mapping; callers can `switch` on it.

- `COMPLETED` — model exited without asking for another tool.
- `STOP_CONDITION` — the user-supplied `StopCondition` fired (e.g. a
  specific tool was called).
- `MAX_TURNS` / `MAX_TOOL_CALLS` / `TOOL_ERRORS` — `Limits` cap hit.
- `BUDGET` — `Budget.cents()` reached before the next model call.
- `GUARDRAIL_BLOCK` — a `Guardrail` threw a `GuardrailViolationException`.
- `AUTONOMY_BLOCK` — autonomy denied a tool that isn't
  `ACT_WITH_APPROVAL`.
- `NEEDS_APPROVAL` — destructive tool fired under `ACT_WITH_APPROVAL`
  and the `ApprovalHandler` chose `pauseForHuman()`.
- `TIMEOUT` / `CANCELLED` — `CancelAndTimeoutHook` fired at a hook
  boundary.
- `ERROR` — anything else; `AgentResult.error()` is populated.

## Composition: `asNode`, `asTool`, `asSkill`

The harness isn't only a terminal entry point — it composes:

- **`asNode(inputAttribute)`** returns a `HarnessAgentNode` that runs
  the harness inline against the surrounding `FlowContext`. Reads the
  user turn from the named attribute slot (default `"input"`), and
  routes on `"completed"` / `"max_turns"` / `"needs_approval"` /
  `"blocked"`. This is how `ParentalLeaveAgentFlow` folds the reasoning
  phase into a flow that also owns an `ApprovalGateNode` and
  fulfilment nodes.
- **`asTool(name, description)`** wraps the harness as a `Tool` an
  orchestrator agent can call. The orchestrator-sub-agent pattern in
  `MarketResearchAgent#orchestrator()` uses this to delegate to narrowly
  scoped sub-agents.
- **`asSkill(List<String> scopes)`** runs the harness as a scoped
  sub-flow via `ScopedContexts`. Child actor scopes are intersected with
  the parent's.

All three paths roll the child's cost into the parent's
`FlowContextKeys.COST_SPENT_CENTS` and respect
`Limits.maxDelegationDepth()`.

## Hooks

`AgentHook` has five callbacks:

```java
void beforeModelCall(ModelCallContext ctx);
void afterModelCall(ModelCallContext ctx, ChatResponse response);
ToolCallDecision beforeToolCall(ToolCallContext ctx);
void afterToolCall(ToolCallContext ctx, ToolCallOutcome outcome);
void onTurnEnd(TurnSnapshot snapshot);
```

The `ToolCallDecision` return from `beforeToolCall` is the hook's
chance to:

- `proceed()` — let the call run as usual.
- `deny(reason)` — turn the request into an error JSON the model sees.
- `replaceArguments(map)` — rewrite the arguments and proceed.
- `shortCircuit(result)` — skip execution and inject the result.
- `requireApproval()` — raise the autonomy gate.

Hooks are composed in order (user hooks last) by the harness; the
`AgentHooks` composite re-throws `EasyFlowException` subclasses so that
cancel / timeout / budget / autonomy exceptions keep their meaning
instead of being swallowed in a log line.

## Context policy

`ContextPolicy` shapes the message history before every model call:

- `keepAll()` — identity (default).
- `slidingWindow(n)` — keep the last `n` messages plus the system
  message.
- `tokenBudget(maxTokens, TokenCounter)` — trim oldest-first until a
  budget is met. Never splits an assistant tool-call message from its
  tool responses, and always keeps the system message.
- `summarizing(ChatClient, thresholdTokens, keepRecent)` — compacts
  older history in place via a summariser model and emits
  `context.compacted`.

The `TokenCounter` SPI defaults to a `length / 4` heuristic so you get
`tokenBudget` for free without pulling in a tokenizer dependency.

## Tool definitions

`AgentNode.ToolRegistrationMode`:

- `NONE` (default) — keep existing Mockito deep-stub chat clients
  happy. The harness does not advertise tools to the model.
- `DEFINITIONS` — convert `Tool`s into `ToolCallback`s with Spring AI's
  internal execution turned off, and pass them through
  `ToolCallingChatOptions.builder().toolCallbacks(...).internalToolExecutionEnabled(false)`.
  The model sees the tools; execution still happens in
  `ToolExecutorNode` under the controls.

Switch modes via `AgentHarness.builder(cc).toolRegistration(DEFINITIONS)`
when you plug a real LLM in.

## Running runs: `HarnessRuntime`

`HarnessRuntime` (same module) submits harness runs on a virtual-thread
executor and returns an `AgentRun` handle. It wires in:

- `CancelAndTimeoutHook` — cancel at the next hook boundary, or stop at
  the deadline.
- `RuntimeEventHook` — translate hook callbacks into `AgentRunEvent`s
  (`Started`, `TurnStarted`, `ToolInvoked`, `NeedsApproval`,
  `Completed`, `Failed`, `Cancelled`) so callers can subscribe via
  `AgentRunListener`.
- `Compensations.rollback(shared)` on `StopReason.ERROR` when
  `rollbackOnError=true`.
- Pause + persist on `NEEDS_APPROVAL`: the run captures a
  `PausedRun` snapshot (with the transcript encoded via
  `TranscriptCodec`) and writes a `FlowCheckpoint` through the
  injected `FlowPersistence`. `HarnessRuntime#approve(runId, toolName)`
  rebuilds the request, grants the approval and re-submits. `reject`
  completes the run with `StopReason.AUTONOMY_BLOCK`.

```java
HarnessRuntime runtime = HarnessRuntime.builder()
    .persistence(new InMemoryFlowPersistence())
    .rollbackOnError(true)
    .build();

AgentRun run = runtime.submit(harness, request, Duration.ofMinutes(2));
run.addListener(ev -> log.info("agent event: {}", ev));
AgentResult result = run.await(Duration.ofMinutes(5));
```

Spring Boot users get a `HarnessRuntime` bean for free from
`EasyFlowHarnessAutoConfiguration` whenever the harness module is on the
classpath and `easyflow.harness.enabled=true` (the default).

## Test kit

`easyflow-test` ships the scripted plumbing the harness is built on:

- `ScriptedChatClient` — a `java.lang.reflect.Proxy`-backed `ChatClient`
  that accepts `respond(ChatResponse)` / `respondWithToolCall(...)` /
  `respondStreaming(...)` scripts, records every request (messages,
  tool definitions sent), and supports the `.options()` / `.tools()`
  fluent API without Mockito deep stubs.
- `FakeChatClient` — a back-compat facade that delegates to
  `ScriptedChatClient`. Existing tests that used
  `FakeChatClient.scripted(...)` keep working.
- `TrajectoryAssertions` (in the harness module) —
  `assertToolOrder(...)`, `assertToolArgs(...)`, `assertStopReason(...)`,
  `assertTurnsAtMost(...)`, `assertCostAtMost(...)`,
  `assertNoToolCalled(...)` with fluent chaining.

## Eval harness

`easyflow-eval` adds `com.easyflow.eval.agent` on top of the runtime:

- `AgentScenario` — id, tags, input, `Expectations`, trials, pass
  threshold.
- `Expectations` — declarative scenario predicates: allowed stop
  reasons, required / forbidden tools, regex on the final reply,
  forbidden substrings, max cost cents, max turns, max tool calls.
- `Judge` / `ScriptedJudge` / `LlmJudge` — optional semantic scoring
  against a rubric.
- `AgentEvalRunner` — runs scenarios with pass@k, per-trial latency and
  cost, dispatches to any `AgentUnderTest` (`HarnessAgentUnderTest`
  provided).
- `AgentEvalReport` + `AgentEvalResult` — structured per-scenario and
  aggregate results with `renderSummary()` and `toSummaryMap()` for
  dashboards.
- `ScenarioLoader` — load / save scenario JSON.
- `EvalBaseline.compare(report)` — regression detection.
- `AgentEvalTests.of(scenarios, runner)` — JUnit 5 `@TestFactory` helper.

## Spring Boot integration

`easyflow-spring-boot-starter` publishes an auto-configuration that is
active whenever the harness module is on the classpath:

```yaml
easyflow:
  harness:
    enabled: true                    # default; set false to opt out
    rollback-on-error: true          # default
    default-budget-cents: 0          # 0 = no default budget
    default-limits:
      max-turns: 8
      max-tool-calls: 40
      max-consecutive-tool-errors: 3
      timeout: 2m
      max-delegation-depth: 3
    metrics:
      tenant-tag: tenant             # tag name for FlowContextKeys.TENANT_ID
      agent-tag: agent               # tag name for AgentHarness#getName
```

Beans contributed by the starter:

- `HarnessRuntime` — shared singleton, wired to any `FlowPersistence`
  bean for pause-at-approval durability.
- `AgentHarnessCustomizer` (functional interface) — any beans of this
  type are applied in order to every harness built via the
  `HarnessBuilderHelper` bean. The starter contributes its own
  `harnessMetricsCustomizer` whenever a `MeterRegistry` is present; it
  adds a `HarnessMetricsHook` that emits `easyflow.harness.turns`,
  `easyflow.harness.tokens.prompt`, `easyflow.harness.tokens.completion`
  and `easyflow.harness.cost.cents` with `tenant` / `agent` tags.
- `HarnessBuilderHelper` — convenience bean exposing `apply(builder)`
  which bakes the default limits + default budget + all customizers
  into any caller-supplied `AgentHarness.Builder`.
- `NodeDefaults` — applies `easyflow.default-max-steps` to any
  programmatically constructed `Node` or `Flow`.

## Reference deployments

- **Parental Leave agent** (`easyflow-examples/leave`) — a pausable
  flow whose reasoning phase is a `HarnessAgentNode`, followed by an
  `ApprovalGateNode` and idempotent fulfilment nodes with
  compensations. Demonstrates identity propagation, taint tracking,
  JDBC-backed pause-at-approval, and a MockMvc-driven HTTP surface.
- **Market Research orchestrator** (`easyflow-examples/MarketResearchAgent`)
  — one orchestrator harness owning three sub-agent harnesses via
  `asTool(...)`, a 60¢ cost cap, a 2-minute timeout, a
  `GuardrailChain` applied to every model call and tool, and
  auto-roll-up of child spend into the parent's budget.
- **ReAct agent** (`easyflow-examples/ReactAgentFlow`) — the canonical
  reason-act loop collapsed into a single `AgentHarness` built via
  `ReactAgentFlow#harness(...)`.
- **Multi-agent debate** (`easyflow-examples/MultiAgentDebateFlow`) —
  two debater harnesses plus a judge harness that calls a sentinel
  `declare_winner` tool; the debate's round cap is enforced via
  `Limits#maxTurns` on the judge.

## See also

- `04-agent-system.md` — the primitives the harness is built on.
- `03-core-concepts.md` — `Node`, `Flow`, `FlowContext`.
- `CHANGELOG.md` — the complete history of what shipped and what
  behaviour changed across phases 1 through 8.
