# EasyFlow Framework — Agent System

## Overview

The agent system in `easyflow-spring-ai` (package `com.easyflow.agent`)
integrates LLMs into EasyFlow flows via Spring AI's `ChatClient`. An
`AgentNode` sends conversation history to the model, parses the
response, and routes on whether the model asked for a tool call. A
companion `ToolExecutorNode` dispatches the requested tools, feeds the
results back into the conversation, and returns control to the agent.

Both nodes are low-level primitives. **For new code, prefer the
`AgentHarness`** from the `easyflow-harness` module
(see [09-agent-harness.md](09-agent-harness.md)): it configures every
knob (guardrails, autonomy, limits, context policy, cost budget, stop
condition, memory, hooks) once on a builder and applies them uniformly
to every per-run node graph it builds internally.

## Components

### `AgentNode` (`com.easyflow.agent.AgentNode`)

A `Node<AgentContext, ChatResponse>` with the lifecycle:

- `prep(shared)` — reads the `AgentContext` from the shared context
  via `AgentContextAccess.get(shared)`, enforces the per-run budget
  pre-check (`FlowContextKeys.BUDGET_CENTS` vs
  `FlowContextKeys.COST_SPENT_CENTS`, throwing `BudgetExceededException`
  when the next call would exceed the cap).
- `exec(context)` — three overridable steps:
  1. `beforeModelCall(ctx)` — apply `PROMPT`-stage guardrails (rewrites
     persist into history), run `ContextPolicy#prepare`, fire
     `AgentHook#beforeModelCall`.
  2. `invokeModel(ctx)` — run `chatClient.prompt().messages(...)
     .options(...)[.tools(...)].call().chatResponse()`. The optional
     tool callbacks come from `ToolDefinitions.of(context.getAvailableTools())`
     when `toolRegistration=DEFINITIONS`.
  3. `afterModelCall(ctx, response)` — apply `RESPONSE`-stage
     guardrails, append the `AssistantMessage`, update
     `COST_SPENT_CENTS` from `ChatResponse.getMetadata().getUsage()`,
     emit audit + fire `AgentHook#afterModelCall`.
- `post(shared, context, response)` — returns `"call_tool"` if the
  response has tool calls, `"max_turns"` if the per-run turn limit was
  hit, otherwise `"default"`.

Configuration setters:

- `setGuardrails(GuardrailChain)` — PROMPT + RESPONSE guardrails.
- `setContextPolicy(ContextPolicy)` — history shaping.
- `setHooks(AgentHooks)` — composite of `AgentHook`s.
- `setMaxTurns(int)` — per-run loop cap (reads / writes
  `FlowContextKeys.AGENT_TURNS`).
- `setToolRegistration(ToolRegistrationMode)` — `NONE` (default) or
  `DEFINITIONS` (advertise tools to the model with Spring AI's
  internal execution turned off).
- `setCostEstimator(CostEstimator)` — convert token usage into cents.

### `StreamingAgentNode`

Subclass that overrides `invokeModel` only; iterates
`chatClient.prompt().stream().chatResponse()` and merges tool calls
across chunks (de-duplicated by id, usage taken from the last chunk).
All other `AgentNode` behaviour (budget, guardrails, hooks, metrics)
applies unchanged. Set `setBufferUntilGuardrailed(true)` to hold chunks
back until `RESPONSE` guardrails pass.

### `AgentContext`

Holds per-run agent state:

| Field | Type | Purpose |
|---|---|---|
| `messages` | `List<Message>` | Conversation history (system + user + assistant + tool messages) |
| `variables` | `Map<String, Object>` | Agent-local scratch (not shared across runs) |
| `lastResponse` | `ChatResponse` | Most recent LLM response |
| `availableTools` | `List<Tool>` | Tools the agent may call |

Install it on the shared `FlowContext` via
`AgentContextAccess.set(shared, agentContext)` before running the flow.

### `Tool` (`com.easyflow.agent.Tool`)

Functional interface for executable capabilities:

- `getName()` — tool identifier.
- `getDescription()` — human-readable description used by the LLM when
  deciding which tool to call.
- `execute(Map<String, Object> arguments)` — business logic, returns
  the string result the model sees as the tool response.
- `execute(Map<String, Object> arguments, ToolInvocationContext ctx)` —
  default method that threads actor / scopes / tenant / correlation
  through to the tool implementation. Preferred over the unary form.
- `argumentSchema()` — optional JSON Schema the executor validates
  against before dispatch.
- `readOnly()` — flag used by `AutonomyPolicy.OBSERVE` to decide whether
  the call is allowed.
- `trustedOnly()` + `untrustedAwareArguments()` — refuse to run with
  tainted arguments unless explicitly allow-listed.

### `ToolExecutorNode` (`com.easyflow.agent.ToolExecutorNode`)

A `Node<AgentContext, Boolean>` that iterates every tool call on
`lastResponse.getResult().getOutput().getToolCalls()` and:

1. Runs `TOOL_ARGS` guardrails on the raw JSON arguments.
2. Fires `AgentHook#beforeToolCall(ctx)` — honours the returned
   `ToolCallDecision` (`proceed`, `deny`, `replaceArguments`,
   `shortCircuit`, `requireApproval`).
3. Evaluates `AutonomyPolicy` on the resolved tool. `OBSERVE` allows
   only `readOnly()` tools; `SUGGEST` blocks destructive tools and
   routes them back to the model as a suggestion; `ACT_WITH_APPROVAL`
   requires a matching `AutonomyApprovals.grant(...)` on the shared
   context; `FULL_AUTONOMY` always allows.
4. Invokes `Tool#execute(args, ToolInvocationContext)`.
5. Runs `TOOL_RESULT` guardrails on the string result.
6. Appends a `ToolResponseMessage` and emits the `tool.call` /
   `tool.result` audit events.
7. Honours `setMaxToolCalls(int)` / `setMaxConsecutiveToolErrors(int)`;
   throws `ToolCallLimitException` at the cap.
8. Returns `"return_to_agent"` to loop back, `"default"` to exit.

### `MemoryStoreBridge` (`com.easyflow.agent.MemoryStoreBridge`)

Bridges a `com.easyflow.memory.MemoryStore` into the agent's
`AgentContext`:

- `hydrate(store, context, shared, window)` — reads the recent `window`
  turns for the session and prepends them to `context.getMessages()`.
- `persist(store, context, shared)` — writes every message added since
  the last `hydrate` (`PERSIST_START_KEY` on `AgentContext.variables`)
  back to the store.

The harness calls both automatically when
`MemoryOptions.of(store, window)` is configured.

## Typical ReAct flow

```
shared context
  └── agentContext (AgentContext)
        ├── messages: [SystemMessage, UserMessage, ...]
        ├── availableTools: [getProfile, searchPolicy, calcEligibility, createCase]
        └── lastResponse: (populated after AgentNode.exec)

AgentNode ──post→ "call_tool" ──→ ToolExecutorNode ──post→ "return_to_agent" ──→ AgentNode
                      │                              │
                      └────────── "default" ─────────┘ (END)
                      │
                      └────────── "max_turns" ────────────────→ terminal
```

This is also the exact graph the `AgentHarness` builds internally for
every run — see [09-agent-harness.md](09-agent-harness.md) for how it
wraps it with stop conditions, limits, budget enforcement and trajectory
recording.

## Extending the agent system

1. **Custom tools** — implement `Tool`, override `readOnly()`,
   `trustedOnly()` and `argumentSchema()` as appropriate, add to
   `AgentContext.availableTools` (or pass to `AgentHarness.Builder#tool`).
2. **Custom hooks** — implement `AgentHook` for cross-cutting concerns
   (metrics, cost accounting, approval policy, cache). Attach via
   `AgentHarness.Builder#hook` or
   `ToolExecutorNode#setHooks` / `AgentNode#setHooks` when wiring the
   nodes directly.
3. **Custom guardrails** — implement `Guardrail` for one of
   `Stage.PROMPT`, `Stage.RESPONSE`, `Stage.TOOL_ARGS`, `Stage.TOOL_RESULT`.
   Rewritten text persists into the conversation and the audit record.
4. **Custom context policy** — implement `ContextPolicy#prepare` to
   trim, summarise, or reorder messages before every model call.

## Spring AI compatibility

Pinned to Spring AI `1.0.0-M6`. Breaking changes between milestones are
tracked in `CHANGELOG.md`; the harness module isolates callers from most
of them.
