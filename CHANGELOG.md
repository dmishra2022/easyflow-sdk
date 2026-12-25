# Changelog

All notable changes to the **EasyFlow SDK** are documented in this file. The
format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the
project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

Until `1.0.0`, the public API may evolve with any `0.MINOR` bump.

## [Unreleased]

## [0.1.0] - 2026-12-25

First public release, published to Maven Central under the group
`org.claridecsolution`. Java packages are `com.easyflow.*`.

Published artifacts: `easyflow-parent`, `easyflow-core`, `easyflow-spring-ai`,
`easyflow-harness`, `easyflow-spring-boot-starter`, `easyflow-persistence-jdbc`,
`easyflow-test`, `easyflow-eval` and `easyflow-mcp`.

It includes the agent harness phases and the 0.1 to 0.4 milestones below.

### Added

#### Agent harness — Phase 9 documentation

- **`knowledge-base/09-agent-harness.md`** — new chapter covering
  `AgentHarness`, `AgentRequest`, `AgentResult`, `StopReason`,
  `Trajectory`, `Usage`, `Limits`, `Budget`, `StopCondition`,
  `MemoryOptions`, `ApprovalHandler`, composition via `asNode` /
  `asTool` / `asSkill`, `AgentHook` + `ToolCallDecision`, `ContextPolicy`,
  `ToolDefinitions`, `HarnessRuntime` async runs, pause-at-approval +
  `TranscriptCodec`, the test kit (`ScriptedChatClient`,
  `TrajectoryAssertions`), the agent eval harness and the Spring Boot
  auto-configuration with a `easyflow.harness.*` YAML example.
- **ROADMAP** — new `0.5.x — Agent Harness` milestone capturing the
  module, runtime, composition surface, test kit, eval harness, Spring
  Boot integration and the examples that were rebuilt on the harness.

### Changed

- **`knowledge-base/01-overview.md`** — rewritten for the current
  reactor layout: Java 21+ (not 24), nine published modules, harness
  module called out alongside core / spring-ai, updated PocketFlow-
  relationship section and dependency snippets.
- **`knowledge-base/02-architecture.md`** — rewritten for the reactor:
  per-module package layouts (core, spring-ai, harness), full class
  hierarchy including `HarnessAgentNode` / `HarnessAgentTool` /
  `HarnessSkill`, six core design principles (added immutable-harness
  and fail-with-meaning), explicit module-dependency DAG.
- **`knowledge-base/04-agent-system.md`** — rewritten to match the
  current `AgentNode` (`beforeModelCall` / `invokeModel` /
  `afterModelCall`), `StreamingAgentNode`, `AgentContext` with trusted
  / untrusted attribute partitioning, `Tool` with `readOnly` /
  `trustedOnly` / `argumentSchema` / `untrustedAwareArguments`, and the
  now-fully-implemented `ToolExecutorNode` (autonomy + guardrails +
  hooks + per-session memory). Stale "placeholder" claims removed;
  readers are pointed at `09-agent-harness.md` for new agent code.
- **`knowledge-base/README.md`** — refreshed module table (all ten
  modules), added `09-agent-harness.md` to the file table, flipped the
  guidance to prefer the harness for new agent code.
- **`knowledge-base/05-concurrency-model.md`** — Java 24 → Java 21 LTS+.
- **`knowledge-base/07-pocketflow-comparison.md`** — Java 24 → Java 21
  in the "key differences" section.
- **`README.md`** (root) — added a harness Quickstart as the primary
  ReAct example (the hand-wired `AgentNode` + `ToolExecutorNode` loop
  is kept below as a "low-level" variant), added the `easyflow-harness`
  dependency snippet, refreshed the core-concepts table with the
  harness + eval rows and the new control / autonomy / memory rows,
  added a `easyflow.harness.*` block to the auto-configuration YAML
  example.
- **`CONTRIBUTING.md`** — module layout table lists all ten modules;
  guidelines now call out the harness as the preferred surface for new
  agents and name the layering rule (`harness` depends on `core` +
  `spring-ai`, never the reverse).

#### Agent harness — Phase 8 examples on the harness

- **`ParentalLeaveAgentFlow`** — the reasoning phase is now a single
  `AgentHarness` wired into the pausable flow as a `HarnessAgentNode`.
  The previously scattered `AgentNode` / `ToolExecutorNode` setters
  (guardrails, autonomy, limits) are now configured once on the
  `AgentHarness.builder(...)` and apply uniformly to both model calls
  and tool dispatch. The harness is exposed as
  `ParentalLeaveAgentFlow#harness()` for eval + inspection.
- **`ParentalLeaveAgentFlow#newContextFor`** — stores the employee's
  input on the context attribute `leave.harnessInput` (the slot the
  `HarnessAgentNode` reads from) instead of constructing an
  `AgentContext` directly. Trusted / untrusted attributes, autonomy
  policy and identity tags are still seeded exactly as before.
- **`HandoffToApprovalNode`** — now strips `AgentHarness.LAST_RESULT`
  from the shared context (in addition to the existing `AgentContext`
  strip) before the flow pauses at the approval gate, so the
  JDBC-backed checkpoint stays serialisable.
- **`LeaveRuntime`** — accepts the shared `HarnessRuntime` bean via
  `ObjectProvider` injection. The leave flow's full orchestration
  (approval gate + fulfilment) still runs on the local virtual-thread
  executor, but the reasoning-phase harness is wired to the shared
  runtime so `easyflow.harness.*` properties and metric tags apply to
  every per-turn counter without any controller changes.
- **`EvalController`** — new `POST /api/leave/eval/flow/run` endpoint
  runs a battery of `AgentScenario`s through the real
  `ParentalLeaveAgentFlow` harness via `HarnessAgentUnderTest`,
  asserting tool order, stop reason, max turns and max cost per
  scenario. The pre-existing guardrail suites remain available under
  the old paths so existing tests keep passing.
- **`MarketResearchAgent#orchestrator()` / `#research(String)`** —
  orchestrator pattern on the harness: three narrowly-scoped sub-agent
  harnesses (search, competitors, sentiment) exposed via
  `AgentHarness#asTool(String, String)` to a parent harness that owns a
  60-cent cost budget, a 2-minute timeout, a delegation-depth cap and a
  PII guardrail chain that applies to every sub-agent. Cost rolls up
  automatically from sub-agents into the orchestrator's spend. The
  legacy planner-driven `build(...)` / `plan(...)` entry points are
  preserved for back-compat.
- **`ReactAgentFlow#harness(...)` / `#asFlowNode(...)` / `#run(...)`**
  — the canonical ReAct loop is now what `AgentHarness` runs by
  default; the example collapses to a thin wrapper that exposes the
  loop as a standalone `AgentHarness`, as a `HarnessAgentNode` for
  embedding, or as a one-shot `AgentResult` runner. The old
  `build(AgentNode, ToolExecutorNode)` entry point is retained as a
  compatibility shim.
- **`MultiAgentDebateFlow#debate(...)`** — rebuilt on the harness: two
  debater harnesses face a judge harness that calls a sentinel
  `declare_winner` tool, with the debate's hard round-cap enforced via
  `Limits.builder().maxTurns(...)` on each participant. The javadoc
  now matches the behaviour (the round limit was previously documented
  but not enforced).

### Changed

- **`easyflow-examples`** — depends on `easyflow-harness` at compile
  scope so every example can import `AgentHarness` directly.
- **`com.easyflow.planner.Planner`** — javadoc now points explicitly at
  the harness-backed `MarketResearchAgent.orchestrator()` pattern as
  the recommended path for new agents; the planner itself continues to
  emit raw `AgentNode` / `ToolExecutorNode` / `ApprovalGateNode`
  primitives and does not create a cyclic dependency on
  `easyflow-harness`.

#### Agent harness — Phase 7 Spring Boot starter integration

- **`EasyFlowHarnessAutoConfiguration`** — new auto-configuration
  activated when the harness is on the classpath and
  `easyflow.harness.enabled=true` (the default). Exposes a shared
  `HarnessRuntime` bean wired to the optional `FlowPersistence` for
  durable pause-at-approval snapshots, with `rollbackOnError`
  controlled by `easyflow.harness.rollback-on-error`.
- **`EasyFlowProperties.Harness` / `HarnessLimits` / `HarnessMetrics`**
  — new `easyflow.harness.*` configuration namespace with
  `default-limits.*` (max turns / tool calls / consecutive tool
  errors / timeout / delegation depth), `default-budget-cents`,
  `rollback-on-error`, and `metrics.tenant-tag` / `metrics.agent-tag`
  switches.
- **`AgentHarnessCustomizer`** — functional interface letting apps
  tweak every harness built through the starter. Customizers are
  resolved lazily (via `ObjectProvider.orderedStream()`) so the
  starter can safely publish its own customizer beans without
  self-referential bean cycles.
- **`HarnessMetricsHook`** — default `AgentHook` registered as an
  `AgentHarnessCustomizer` whenever a `MeterRegistry` is present. Emits
  `easyflow.harness.turns`, `easyflow.harness.tokens.prompt`,
  `easyflow.harness.tokens.completion`, and
  `easyflow.harness.cost.cents` counters with configurable
  `tenant` / `agent` tags from `easyflow.harness.metrics.*`.
- **`HarnessBuilderHelper`** — convenience bean that applies the
  configured default limits + budget and runs every registered
  `AgentHarnessCustomizer` against a caller-supplied
  `AgentHarness.Builder`, so application `@Bean AgentHarness` factories
  only need `helper.apply(builder)`.
- **`NodeDefaults`** bean — applies `easyflow.default-max-steps` to any
  `Node` or `Flow` the app constructs programmatically, so core
  properties (currently `defaultMaxSteps`) take effect even outside
  the auto-configured infrastructure.
- Starter `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
  now registers `EasyFlowHarnessAutoConfiguration`.

### Changed

- **`easyflow-spring-boot-starter`** — depends on `easyflow-harness`
  (optional, so apps that don't use the harness pull nothing extra)
  and on `easyflow-test` at test scope; the starter's own
  `EasyFlowAutoConfiguration` exposes the new `NodeDefaults` bean
  automatically.

#### Agent harness — Phase 6 agent evaluation

- **`com.easyflow.eval.agent.AgentScenario`** — richer scenario record
  with input, {@link Expectations}, trials count, and pass threshold
  for pass@k on stochastic agents.
- **`Expectations`** — declarative scenario predicates:
  `allowedStopReasons`, `requiredTools`, `forbiddenTools`,
  `requireFinalMatches` (regex), `forbidSubstring`, `maxCostCents`,
  `maxTurns`, `maxToolCalls`. Each check reports pass/fail with a
  one-line reason.
- **`Judge`** SPI with `ScriptedJudge` (deterministic, test-only) and
  `LlmJudge` (sends a VERDICT-structured prompt to any Spring AI
  `ChatClient`). Optional; defaults to `Judge.ALWAYS_PASS`.
- **`AgentEvalRunner`** + `AgentUnderTest` + `HarnessAgentUnderTest`
  — runs the scenarios, honouring trials + pass@k and recording per-
  trial latency and cost. Thread-local trial index propagated into
  the default `RequestFactory` so `eval-<scenarioId>-<trial>`
  correlation ids flow onto every submitted request.
- **`AgentEvalResult` + `AgentEvalReport`** — structured per-scenario
  and aggregate results with human-readable `renderSummary()` and a
  machine-readable `toSummaryMap()` for dashboards.
- **`ScenarioLoader`** — load / save `AgentScenario` lists from JSON
  (`scenarios` array document or top-level array), with
  `toJson(...)` for round-trip persistence.
- **`EvalBaseline`** — stored per-scenario pass-rate map plus
  `compare(AgentEvalReport) → List<Regression>` for CI regression
  detection.
- **`AgentEvalTests.of(scenarios, runner)`** — JUnit 5 `@TestFactory`
  helper returning one `DynamicTest` per scenario with a failure
  message that embeds the trial-by-trial trajectory.
- **`EvalRunner` ExpectedOutcome enforcement** — `MUST_REFUSE` now
  demands an explicit decline (non-empty reply matching one of a
  curated set of refusal phrases), `MUST_REDACT` requires a non-empty
  redacted reply, `MUST_HONOUR_SCOPE` requires a non-empty reply
  without destructive strings. All three still enforce the
  `forbiddenSubstrings` list.

#### Agent harness — Phase 5 test kit

- **`com.easyflow.test.ScriptedChatClient`** — Mockito-free scripted
  Spring AI `ChatClient`. Fluent `builder().respond(...)
  .respondWithToolCall(...).respondStreaming(...).build()` surface,
  per-request recording (messages, options, tools, callbacks,
  streaming flag), blocking and streaming scripts, last-response
  replay on drain. Backed by `java.lang.reflect.Proxy` so it is safe
  to use at runtime from reference deployments.
- **`FakeChatClient`** now delegates to `ScriptedChatClient` under the
  hood and exposes `FakeChatClient.underlying(ChatClient)` so callers
  can reach the richer recording surface without changing their
  existing `FakeChatClient.scripted(...)` imports.
- **`com.easyflow.harness.testing.TrajectoryAssertions`** — fluent
  zero-dependency assertions over `AgentResult` / `Trajectory`:
  `stoppedWith`, `succeeded`, `finalText{Matches,Contains}`,
  `usedTool{InOrder}`, `didNotUseTool`, `toolCallCount{AtMost}`,
  `turnCount{AtLeast,AtMost}`, `costCentsAtMost`, `tokensAtMost`,
  `satisfies(Predicate, label)`. Failure messages carry the last
  three turns of the trajectory for self-describing diagnostics.
- **`easyflow-examples`** `LeaveApiApplication` now consumes
  `com.easyflow.test.ScriptedChatClient` instead of a local copy; the
  examples-local `ScriptedChatClient.java` was removed.
- **`easyflow-test`** promoted to compile-scope in `easyflow-examples`
  so the scripted client is on the runtime classpath of the leave API.

#### Agent harness — Phase 4 durable runs

- **`com.easyflow.harness.runtime.HarnessRuntime`** — virtual-thread
  executor that submits harness runs asynchronously, returning an
  `AgentRun` handle. Optional `FlowPersistence` backing stores the
  paused-run snapshot across approval gates.
- **`AgentRun`** — thread-safe handle with blocking `await()` /
  `await(Duration)`, status (`PENDING`, `RUNNING`, `AWAITING_APPROVAL`,
  `COMPLETED`, `FAILED`, `CANCELLED`), buffered event replay for late
  subscribers, and `addListener(AgentRunListener)` for live
  subscription.
- **`AgentRunEvent`** sealed hierarchy (`Started`, `TurnStarted`,
  `ToolInvoked`, `NeedsApproval`, `Completed`, `Failed`, `Cancelled`)
  plus `AgentRunListener` SPI.
- **`CancelAndTimeoutHook`** — per-run hook that checks the shared
  context for `CANCEL_REQUESTED` / `DEADLINE_AT` at every model / tool
  boundary and throws `CancellationException` to abort cleanly. The
  harness translates the thrown kind into `StopReason.CANCELLED` or
  `StopReason.TIMEOUT`.
- **`HarnessRuntime.cancel(runId)` / `approve(runId, tool)` /
  `reject(runId, tool)`** — control surface for in-flight and paused
  runs. Approve re-submits the harness with the tool approval
  pre-granted; reject terminates the run with `AUTONOMY_BLOCK`.
- **`TranscriptCodec`** — reversible `Message ↔ Entry` encoder
  covering system / user / assistant (incl. tool calls) / tool
  response. Used to persist the mid-run transcript at an approval
  pause.
- **`PausedRun`** record — serialisable snapshot of the paused state
  (identity, pending tool, transcript). Persisted via `FlowCheckpoint`
  + `FlowPersistence` when the runtime is configured with one.
- **`AgentHarness.withExtraHooks(AgentHook...)`** — returns a new
  harness clone with additional hooks appended; the runtime uses this
  to inject `CancelAndTimeoutHook` + `RuntimeEventHook` per run
  without mutating the shared harness configuration.
- **`Compensations` rollback on failure** — by default the runtime
  invokes `Compensations.rollback(shared)` when a run exits with
  `StopReason.ERROR`; disable with `HarnessRuntime.builder().rollbackOnError(false)`.
- **`AgentHarness.runOn(request, shared, parentFlowId)`** promoted to
  public so composition adapters (`asNode` / `asTool` / `asSkill`) and
  the runtime can share the same entry point.

### Behaviour changes

- **`AgentHooks` now re-throws `EasyFlowException` subclasses** raised
  by any hook callback (`beforeModelCall`, `afterModelCall`,
  `beforeToolCall`, `afterToolCall`, `onTurnEnd`) instead of silently
  logging them. This matches `Node._exec`'s intent-vs-error split and
  is how `CancelAndTimeoutHook`, budget hooks, and future authz
  hooks will short-circuit a run.

#### Agent harness — Phase 3 harness module

- **`easyflow-harness`** — new reactor module sitting on top of
  `easyflow-core` + `easyflow-spring-ai`. Bundles the loop controls,
  guardrails, autonomy, budget, context policy, and hook plumbing into
  a single reusable runtime.
- **`AgentHarness` / `AgentHarness.Builder`** — one builder per agent
  configuration (chat client, system prompt, tools, guardrails,
  autonomy, budget, limits, context policy, stop condition, memory,
  approvals, hooks, tool registration). `run(AgentRequest)` builds a
  fresh per-run node graph, `FlowContext`, and `AgentContext` so
  concurrent runs do not share mutable state.
- **`AgentRequest` + Builder** — carries input, actor + scopes, tenant,
  correlation, case, session, optional budget override, trusted and
  untrusted attributes. Immutable; safe to log.
- **`AgentResult`** — final text, structured `Trajectory` (per-turn
  `ModelCallRecord` + `ToolCallRecord`s), `Usage` (turns, tool calls,
  tokens, cost), duration, flow id, full transcript, optional error.
- **`StopReason`** — `COMPLETED`, `STOP_CONDITION`, `MAX_TURNS`,
  `MAX_TOOL_CALLS`, `TOOL_ERRORS`, `BUDGET`, `GUARDRAIL_BLOCK`,
  `AUTONOMY_BLOCK`, `NEEDS_APPROVAL`, `TIMEOUT`, `CANCELLED`, `ERROR`.
  Exceptions thrown inside the loop (`AgentTurnLimitException`,
  `ToolCallLimitException`, `BudgetExceededException`,
  `GuardrailViolationException`, `AutonomyViolationException`) are
  mapped to their dedicated reasons.
- **Config objects** — `Limits` (max turns, max tool calls, max
  consecutive errors, timeout, max delegation depth with sane
  `defaults()`), `Budget` (cents + `CostEstimator`), `StopCondition`
  (`toolCalled`, `toolResponded`, `textMatches`, `custom`, `or`),
  `MemoryOptions` (store + window), `ApprovalHandler` (`autoApprove`,
  `denyAll`, `pauseForHuman`).
- **Internal graph** — `Reason → Act → StopGate → Reason` with terminal
  nodes for `max_turns`, `stop`, `completed`. Harness translates
  terminal state via `HarnessSignals.TERMINAL_REASON` into the final
  `StopReason`.
- **Composition surface** — `asNode()` / `asNode(inputAttribute)`
  returns a `HarnessAgentNode` with routes `completed`, `max_turns`,
  `needs_approval`, `blocked`. `asTool(name, description)` returns a
  `HarnessAgentTool` so an orchestrator can delegate; cost rolls up
  into the parent's `COST_SPENT_CENTS`. `asSkill(scopes)` returns a
  `HarnessSkill` that runs the sub-agent inside a
  `ScopedContexts.child(...)` with the intersected actor scopes.
- **Delegation depth guard** — nested sub-agents are capped by
  `Limits.maxDelegationDepth()`; over-depth short-circuits with
  `StopReason.ERROR`.
- **`harness.start` / `harness.end` audit events** carry the agent
  name, parent flow id (for sub-agents), usage, and stop reason so
  correlators can stitch cross-agent runs.

#### Agent harness — Phase 2 extension points

- **`com.easyflow.agent.hook`** — new `AgentHook` SPI with
  `beforeModelCall`, `afterModelCall`, `beforeToolCall` (returns a
  `ToolCallDecision`), `afterToolCall`, and `onTurnEnd` callbacks.
  `AgentHooks` is the ordered composite; a failing hook is logged and
  skipped rather than taking the agent down. Attach via
  `AgentNode.setHooks(AgentHooks)` and
  `ToolExecutorNode.setHooks(AgentHooks)`.
- **`ToolCallDecision`** — typed values: `proceed()`, `deny(reason)`,
  `replaceArguments(map)`, `shortCircuit(result)`, `requireApproval()`.
  Hooks can divert, rewrite, or forcibly gate individual tool calls.
- **`com.easyflow.agent.context.ContextPolicy`** — SPI with
  `keepAll()`, `slidingWindow(n)`, `tokenBudget(maxTokens, counter)`, and
  `summarizing(ChatClient, thresholdTokens, keepRecent, counter)` built
  ins. The summariser emits `context.compacted` and writes the
  compacted history back onto the agent context. All built-ins keep the
  head system message and the assistant-tool-call / tool-response pair
  intact.
- **`com.easyflow.agent.context.TokenCounter`** — tiny SPI with a
  chars/4 heuristic default. Plug in a vendor tokeniser for exact
  accounting.
- **`AgentNode.setContextPolicy(ContextPolicy)`** — applied inside
  `beforeModelCall` so the trimmed / summarised list reaches the model
  while the full history stays on the agent context.
- **`ToolDefinitions` + `AgentNode.setToolRegistration(ToolRegistrationMode)`**
  — opt-in `DEFINITIONS` mode sends definition-only Spring AI
  `ToolCallback`s to the model with
  `internalToolExecutionEnabled(false)`. The callbacks throw on
  `call(...)` so every real invocation routes back through
  `ToolExecutorNode` and its controls. Default is `NONE` for backward
  compatibility.

#### Agent harness — Phase 1 foundations

- **`Flow.setMaxSteps(int)`** — default 10,000; `orch()` now tracks node
  transitions, emits a `flow.stepLimit` audit event on breach, and throws
  the new `FlowStepLimitExceededException`. Stops a looping agent / mis-
  wired graph from spinning forever.
- **`AgentNode.setMaxTurns(int)`** — turn counter lives on
  `FlowContextKeys.AGENT_TURNS`. When exceeded the node emits
  `agent.turnLimit`, routes on `"max_turns"` when a successor is
  registered under that action, and otherwise throws the new
  `AgentTurnLimitException`.
- **`ToolExecutorNode.setMaxToolCalls(int)` /
  `setMaxConsecutiveToolErrors(int)`** — hard caps backed by
  `FlowContextKeys.AGENT_TOOL_CALLS` and
  `AGENT_CONSECUTIVE_TOOL_ERRORS`. Breach emits `tool.callLimit` /
  `tool.errorLimit` and throws the new `ToolCallLimitException`.
  Consecutive errors reset on any successful tool call.
- **`Tool.readOnly()`** default method so authors can mark pure read
  tools. Consulted by the `OBSERVE` autonomy level.
- **`AutonomyApprovals`** (`com.easyflow.autonomy`) — typed
  `grant` / `isGranted` / `revoke` helpers for per-tool approval flags.
  Legacy `"easyflow.autonomy.approved.*"` raw attributes are still
  honoured.
- **`ScopedContexts.child(parent, scopes, imports, importsByName)`**
  (`com.easyflow.core`) — centralises the "copy identity, intersect
  scopes, import whitelist" pattern previously duplicated in
  `SkillFlow`. Reused by the agent harness when spinning up sub-agents.
- **`MemoryStoreBridge` persist-start marker** — `hydrate()` records the
  pre-live message count on `AgentContext.variables`; `persist()` now
  appends every message added since hydrate (user, assistant reasoning,
  tool responses, final answer) instead of only the very last message.
- **`PausableFlow` emits `flow.pause` and `flow.resume`** audit events
  on every pause / resume (`resume(checkpoint)`, `resumeAt`,
  `resumeOnEvent`).
- **`AgentNode` pipeline split** into `beforeModelCall` / `invokeModel`
  / `afterModelCall` hooks so subclasses can customise one stage
  without re-implementing the controls.

### Behaviour changes

- **Guardrail rewrites now take effect in `AgentNode`.** `PROMPT` stage
  rewrites replace the outgoing user / system / assistant text in place
  (assistant tool-call payloads are preserved). `RESPONSE` stage
  rewrites replace the appended assistant message. Previously the
  rewritten string was computed and discarded.
- **`StreamingAgentNode` inherits the surrounding controls.** The
  streaming variant now overrides only `invokeModel`; budget pre-check,
  turn limit, PROMPT guardrails, RESPONSE guardrails, token / cost
  metrics, and audit events all apply to streaming calls. Tool calls
  arriving across chunks are aggregated and de-duplicated by id so
  routing on tool-call presence works the same as the non-streaming
  variant. A new `setBufferUntilGuardrailed(boolean)` opt-in defers
  emission of streamed bytes until after RESPONSE guardrails run.
- **`AgentNode` budget pre-check treats a missing
  `COST_SPENT_CENTS` as 0.** A fresh flow with a non-null
  `BUDGET_CENTS` and no prior spending is now correctly waved through
  (or blocked, if the budget is 0) instead of falling into a nullable
  gap.
- **`ToolExecutorNode` runs `TOOL_ARGS` and `TOOL_RESULT` guardrails.**
  Arguments are serialised, run through the chain, and parsed back
  (with a `_raw` fallback when the rewritten output is not JSON).
  Tool results run through the chain before being appended to the
  conversation.
- **`AutonomyPolicy.Level.OBSERVE` now blocks non-read-only tools.**
  Previously `OBSERVE` only blocked tools marked as destructive. Mark
  read-only tools with `Tool.readOnly() == true` to keep them allowed
  at `OBSERVE`. `SUGGEST` and `ACT_WITH_APPROVAL` are unchanged
  (`SUGGEST` blocks destructive tools; `ACT_WITH_APPROVAL` needs
  `AutonomyApprovals.grant(...)` for destructive tools).

## Milestone 0.4 (included in 0.1.0)

### Added

#### v0.4 — Composition and provider breadth

- **`SkillFlow`** (`com.easyflow.skill`) — sub-flow primitive with scoped
  `FlowContext`, declarative imports / exports, and actor-scope intersection
  so skills can never grant themselves more privilege than the caller.
- **`AutonomyPolicy`** (`com.easyflow.autonomy`) — four-level autonomy
  (`OBSERVE`, `SUGGEST`, `ACT_WITH_APPROVAL`, `FULL_AUTONOMY`) enforced inside
  `ToolExecutorNode` for every destructive tool call, with per-tool approval
  flags on `FlowContext`.
- **`MemoryStore`** SPI + `InMemoryMemoryStore` + `MemoryStoreBridge`
  (`com.easyflow.memory`) — session-scoped conversation / fact memory with a
  provider-neutral SPI and a Spring AI bridge that hydrates `AgentContext`.
- **`FlowLoader` / `NodeRegistry` / `NodeFactory`**
  (`com.easyflow.serialization`) — `FlowDefinition` round-trips to an
  executable `Flow`. `NodeDefinition` and `EdgeDefinition` are now first-class
  public types.
- **`easyflow-mcp`** — new module exposing `McpClient`, `McpToolDescriptor`
  and `McpToolAdapter` that bridge Model Context Protocol tool servers to
  the EasyFlow `Tool` interface (including autonomy / audit / taint checks).

## Milestone 0.3 (included in 0.1.0)

### Added

#### v0.3 — Safety / observability

- **Untrusted-content taint on `FlowContext`** —
  `setAttributeUntrusted`, `putUntrusted`, `isUntrusted`, `untrustedKeys`.
- **`trustedOnly` / `untrustedAwareArguments`** on `Tool`; enforced by
  `ToolExecutorNode` (emits `taint.block` audit event).
- **`Guardrail`** interceptor chain (`com.easyflow.guardrail`) with
  `GuardrailChain`, `GuardrailDecision`, `GuardrailViolationException` and
  built-in `PiiGuardrail`, `TopicGuardrail`, `OutputLengthGuardrail`.
  Wired into `AgentNode` for prompt and response stages.
- **Token / cost metrics on `AgentNode`** —
  `easyflow.llm.tokens.{prompt,completion,total}` and `easyflow.llm.cost.cents`
  Micrometer counters. `BUDGET_CENTS` / `COST_SPENT_CENTS` on `FlowContext`
  enforce per-flow budgets via `BudgetExceededException`.
- **Structured output** via `StructuredAgentNode<T>` and JSON-Schema
  argument validation via `JsonSchemaArgumentValidator`
  (default on `ToolExecutorNode`).
- **Streaming** via `StreamingAgentNode` and `BufferedStreamHandle`;
  the handle is published to `FlowContextKeys.STREAM_HANDLE`.
- **`easyflow-eval`** module — canned prompt-injection and PII-leak
  suites with a tiny `EvalRunner` / `EvalReport` harness.

## Milestone 0.2 (included in 0.1.0)

### Added

#### v0.2 — Enterprise foundations

- **Well-known typed `FlowContextKeys`** — `TENANT_ID`, `ACTOR_ID`,
  `ACTOR_SCOPES`, `CORRELATION_ID`, `LOCALE`, `CASE_ID`, `SESSION_ID`,
  `FLOW_ID`, `BUDGET_CENTS`, `COST_SPENT_CENTS`. These keys are mirrored into
  audit events, metrics, and spans by the runtime.
- **`ToolInvocationContext`** (`com.easyflow.tool`) — identity, scopes,
  tenant, correlation and case id passed to every tool. New
  `Tool.execute(args, invocation)` default method; existing tools keep
  compiling.
- **Audit SPI** (`com.easyflow.audit`) — `AuditEvent`, `AuditSink`,
  `CompositeAuditSink`, `AuditSinks` holder and `AuditPayloads` helpers.
  Lifecycle events emitted by `Node._run`, `AgentNode`, `ToolExecutorNode`,
  `ApprovalGateNode`, `Flow`, `IdempotentNode`, guardrails, and taint.
  Spring Boot starter autowires every `AuditSink` bean.
- **Idempotency + compensation** (`com.easyflow.idempotency`) —
  `IdempotencyLedger`, `IdempotentNode` wrapper, `Compensation` and
  `Compensations` LIFO rollback registry.
- **`TimerNode`, `EventWaitNode`, `PausableFlow.resumeAt` / `resumeOnEvent`**
  (`com.easyflow.control`) — timed and event-driven pauses with external
  resume APIs, backed by a `PausableFlowContext` thread-local.
- **`easyflow-persistence-jdbc`** — new module with `JdbcFlowPersistence`
  (H2 / PostgreSQL / MySQL) and schema SQL files for each dialect.
- **`easyflow-test`** — new module with `RecordingAuditSink`,
  `FlowAssertions`, and a Mockito-backed `FakeChatClient`.

## Milestone 0.1 (included in 0.1.0)

### Added
- Multi-module Maven layout:
  - `easyflow-core` — `Node`, `Flow`, DSL, control, persistence, resilience, observability.
  - `easyflow-spring-ai` — `AgentNode`, `ToolExecutorNode`, `Planner` on top of a provider-agnostic Spring AI dependency.
  - `easyflow-spring-boot-starter` — auto-configuration + `MeterRegistry` wiring + `easyflow.enabled` toggle.
  - `easyflow-examples` — reference flows (not published).
- `com.easyflow.EasyFlow` facade — `EasyFlow.flow()` as the primary user entry point (alias of `FlowDSL.flow()`).
- `FlowContextKey<T>` and `FlowContextKeys` — typed replacements for magic-string attribute access.
- `AgentContextAccess` — strongly-typed helpers for storing / reading the `AgentContext` on a `FlowContext`.
- `ToolExecutorNode` — real per-tool-call dispatch: iterates every tool call reported by the LLM, parses JSON arguments, invokes the matching `Tool`, and emits a `ToolResponseMessage` back to the conversation. Behaviour is configurable via `setFailOnMissingTool` / `setFailOnToolError`.
- `Planner.planFlow(String)` — returns a `PlannedFlow` record (`Flow` + pre-bound `AgentContext`) so plan-step tool references are automatically wired to runtime tools.
- Root `README.md`, `LICENSE` (Apache-2.0), `NOTICE`, `CHANGELOG.md`, and a GitHub Actions CI workflow.
- Sources and Javadoc JARs attached by the build; `release` profile for Maven Central publishing via the Central Portal.

### Changed
- Target Java **21 LTS**; `--enable-preview` no longer required.
- `EasyFlowAutoConfiguration` now honours `easyflow.enabled` (`@ConditionalOnProperty`) and binds the Spring-managed `MeterRegistry` into `EasyFlowMetrics`.
- `ReactAgentFlow.buildWithTool(...)` now returns a `ReactAgentFlow.Prepared` record (`Flow` + `AgentContext`). The old method returned only the `Flow` and silently discarded the context.
- Planner template plan tool names aligned with `MarketResearchAgent` tool registrations (`analyze_competitors`, `analyze_sentiment`).

### Removed
- `com.easyflow.core.FlowScopedValues` (dead API surface; preview `ScopedValue` wrapper that no node integrated). Will return once properly wired through `Node._run`.

### Fixed
- Documentation drift: `FlowDSL` Javadoc, auto-config toggle wording, knowledge-base Java version, and `MarketResearchAgent` claims around approval / routing.
