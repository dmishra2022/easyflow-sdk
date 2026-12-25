package com.easyflow.planner;

import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.agent.AgentContext;
import com.easyflow.agent.AgentContextAccess;
import com.easyflow.agent.AgentNode;
import com.easyflow.agent.Tool;
import com.easyflow.agent.ToolExecutorNode;
import com.easyflow.control.ApprovalGateNode;
import com.easyflow.serialization.FlowDefinition;
import com.easyflow.serialization.NodeDefinition;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Planner — converts a high-level goal into an executable {@link Flow}.
 *
 * <p>The planner uses an LLM-backed {@link ChatClient} to generate a
 * step-by-step plan from a natural-language goal, parses the plan into
 * {@link PlanStep} objects, then builds an EasyFlow {@link Flow} with the
 * appropriate node types.</p>
 *
 * <p>Tools registered via {@link #registerTool(String, Tool)} are both
 * advertised to the LLM in the planning prompt and <em>bound to the
 * generated flow</em>: the planner returns a {@link PlannedFlow} that
 * carries the {@link Flow} together with an {@link AgentContext} prepopulated
 * with the tools referenced by the plan. Callers can either run the
 * returned {@link PlannedFlow} directly (which installs the context on the
 * shared {@link FlowContext}) or copy the tool list onto their own
 * {@link AgentContext}.</p>
 *
 * <pre>
 *   Planner planner = new Planner(chatClient);
 *   planner.registerTool("web_search", webSearchTool);
 *   planner.registerTool("analyze_competitors", competitorTool);
 *
 *   PlannedFlow planned = planner.planFlow("Research EV charging market in Europe");
 *
 *   FlowContext&lt;Object&gt; shared = new FlowContext&lt;&gt;(null);
 *   shared.setAttribute("goal", "Research EV charging market in Europe");
 *   planned.run(shared); // auto-attaches the AgentContext
 * </pre>
 *
 * <p>When {@code chatClient} is {@code null} (or the LLM call fails) the
 * planner falls back to a deterministic template plan — handy for tests
 * and offline development.</p>
 *
 * <h2>Harness-backed planner steps (since 0.5)</h2>
 *
 * <p>The nodes the planner emits today are the raw {@code AgentNode} /
 * {@code ToolExecutorNode} / {@code ApprovalGateNode} primitives, so
 * they inherit none of the per-run limits, guardrails, cost budgets or
 * stop conditions the {@code easyflow-harness} module layers on top.
 * When a planned flow needs those controls, wrap each generated
 * {@code AgentNode} step in a {@code HarnessAgentNode} (via
 * {@code AgentHarness.builder(client).…build().asNode()}) at graph-build
 * time; the planner's node graph intentionally exposes the nodes so
 * that a caller can substitute them one-for-one. The examples module
 * ships {@code MarketResearchAgent.orchestrator()} as a worked example
 * of a planner-free, harness-backed orchestrator-with-sub-agents
 * pattern that is the recommended path for new agents.</p>
 */
public class Planner {

    private static final Logger log = LoggerFactory.getLogger(Planner.class);

    private final ChatClient chatClient;
    private final Map<String, Tool> toolRegistry = new LinkedHashMap<>();
    private final PlanParser parser = new PlanParser();

    public Planner(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    /**
     * Register a tool that the planner can assign to plan steps. The
     * registered name is both what the LLM is prompted with and what the
     * generated flow will dispatch on at runtime.
     */
    public void registerTool(String name, Tool tool) {
        toolRegistry.put(name, tool);
    }

    /**
     * Return a read-only view of the registered tools.
     */
    public Map<String, Tool> getTools() {
        return Map.copyOf(toolRegistry);
    }

    /**
     * Plan and build an executable flow from a natural-language goal.
     *
     * <p>Backward-compatible accessor; returns only the {@link Flow}.
     * Prefer {@link #planFlow(String)} which also returns the pre-bound
     * {@link AgentContext}.</p>
     */
    public Flow plan(String goal) {
        return planFlow(goal).flow();
    }

    /**
     * Plan and build an executable flow + pre-bound {@link AgentContext}.
     */
    public PlannedFlow planFlow(String goal) {
        String planText = generatePlanText(goal);

        String flowId = "plan-" + UUID.randomUUID().toString().substring(0, 8);
        FlowPlan plan = parser.parse(planText, flowId, goal);

        Map<String, Node<?, ?>> nodeMap = new LinkedHashMap<>();
        AgentContext agentContext = new AgentContext();

        for (PlanStep step : plan.getSteps()) {
            Node<?, ?> node = buildNode(step);
            node.setName(step.getName() != null ? step.getName() : step.getId());
            nodeMap.put(step.getId(), node);

            // Bind the tool referenced by this step onto the shared AgentContext
            String toolName = step.getToolName();
            if (toolName != null && !toolName.isBlank()) {
                Tool tool = toolRegistry.get(toolName);
                if (tool != null) {
                    if (!agentContext.getAvailableTools().contains(tool)) {
                        agentContext.getAvailableTools().add(tool);
                    }
                } else {
                    log.warn("Plan step '{}' references unregistered tool '{}'",
                            step.getId(), toolName);
                }
            }
        }

        com.easyflow.dsl.FlowDSL.FlowBuilder builder = com.easyflow.dsl.FlowDSL.flow();

        if (!plan.getSteps().isEmpty()) {
            PlanStep firstStep = plan.getSteps().get(0);
            builder.start(nodeMap.get(firstStep.getId()));
        }

        for (PlanEdge edge : plan.getEdges()) {
            Node<?, ?> fromNode = nodeMap.get(edge.getFrom());
            Node<?, ?> toNode = nodeMap.get(edge.getTo());
            if (fromNode != null && toNode != null) {
                fromNode.next(toNode, edge.getAction());
            } else {
                log.warn("Plan edge references unknown nodes: {} -> {}",
                        edge.getFrom(), edge.getTo());
            }
        }

        Flow flow = builder.build();
        return new PlannedFlow(flow, plan, agentContext);
    }

    /* ------------------------------------------------------------------ */
    /*  Serialisable planning (designers, APIs)                           */
    /* ------------------------------------------------------------------ */

    /**
     * Plan a natural-language goal into a serialisable {@link FlowDefinition}
     * instead of live nodes. Each step becomes a {@link NodeDefinition}
     * whose {@code config} carries {@code description} and, when the step
     * references a tool, {@code tool}. Node types are renamed through
     * {@link PlannerOptions#nodeTypeMapping()}.
     *
     * <p>Explanation text (any line of the model output that is not a
     * {@code STEP}/{@code EDGE}/{@code GOAL} line) is forwarded to
     * {@link PlannerOptions#explanationListener()} as it arrives.</p>
     */
    public PlannedDefinition planDefinition(String goal, PlannerOptions options) {
        PlannerOptions opts = options != null ? options : PlannerOptions.defaults();
        requireModelWhenStrict(opts);
        String planText = null;
        if (chatClient != null) {
            planText = callModel(buildPlanningPrompt(goal, opts), opts);
        }
        boolean fromTemplate = planText == null;
        if (fromTemplate) planText = buildTemplatePlan(goal);

        String flowId = "plan-" + UUID.randomUUID().toString().substring(0, 8);
        FlowPlan plan = parser.parse(planText, flowId, goal);
        if (plan.getSteps().isEmpty()) {
            if (opts.strict()) throw new PlanningException("The model's answer contained no steps. Try rephrasing the goal.");
            log.warn("Model output contained no STEP lines; falling back to template plan");
            plan = parser.parse(buildTemplatePlan(goal), flowId, goal);
            fromTemplate = true;
        }

        FlowDefinition definition = toDefinition(plan, opts, Map.of());
        definition.setId(flowId);
        definition.setName(shortName(goal));
        definition.setDescription(goal);
        definition.getMetadata().put("goal", goal);
        definition.getMetadata().put("generatedBy", fromTemplate ? "planner-template" : "planner");
        definition.getMetadata().put("startNodeId", definition.getNodes().get(0).getId());

        String explanation = explanationOf(planText);
        if (explanation.isBlank()) {
            explanation = describeSteps(plan);
        }
        if (fromTemplate) opts.explanationListener().accept(explanation);
        return new PlannedDefinition(definition, PlanLayout.layered(definition), explanation);
    }

    /**
     * Apply a natural-language change request to an existing definition
     * and return the complete updated definition. Configuration of nodes
     * that survive the edit (same id and type) is preserved, so values a
     * user typed in a designer are not lost.
     *
     * <p>Without a chat client the planner understands one instruction
     * deterministically — adding an approval gate ("add an approval before
     * X") — and otherwise returns the definition unchanged.</p>
     */
    public PlannedDefinition refineDefinition(FlowDefinition current, String instruction,
                                              PlannerOptions options) {
        if (current == null) throw new IllegalArgumentException("current definition is required");
        PlannerOptions opts = options != null ? options : PlannerOptions.defaults();
        requireModelWhenStrict(opts);
        Map<String, NodeDefinition> existing = new LinkedHashMap<>();
        current.getNodes().forEach(n -> existing.put(n.getId(), n));

        if (chatClient != null) {
            String text = callModel(buildRefinePrompt(current, instruction, opts), opts);
            if (text != null) {
                FlowPlan plan = parser.parse(text, current.getId(), instruction);
                if (!plan.getSteps().isEmpty()) {
                    FlowDefinition refined = toDefinition(plan, opts, existing);
                    copyHeader(current, refined);
                    String explanation = explanationOf(text);
                    return new PlannedDefinition(refined, PlanLayout.layered(refined),
                            explanation.isBlank() ? "Updated the flow." : explanation);
                }
                if (opts.strict()) throw new PlanningException("The model's answer contained no steps. Try rephrasing the change.");
                log.warn("Refine output contained no STEP lines; applying deterministic fallback");
            }
        }

        FlowDefinition refined = copyOf(current);
        String explanation;
        if (instruction != null && instruction.toLowerCase().contains("approv")) {
            explanation = insertApprovalGate(refined, instruction, opts);
        } else {
            explanation = "No model is configured, so the flow was left unchanged.";
        }
        opts.explanationListener().accept(explanation);
        return new PlannedDefinition(refined, PlanLayout.layered(refined), explanation);
    }

    /** One earlier message in a building conversation; {@code role} is {@code user} or {@code assistant}. */
    public record Turn(String role, String text) {}

    /**
     * The model's answer in a building conversation.
     *
     * @param text     what to show the person: the answer, or the explanation of the change
     * @param proposal the changed workflow, or {@code null} when the model only answered
     * @param notes    settings the model tried to set on steps that don't exist
     */
    public record Reply(String text, PlannedDefinition proposal, List<String> notes) {}

    private static final java.util.regex.Pattern SET_LINE =
            java.util.regex.Pattern.compile("(?i)^\\s*SET\\s+([A-Za-z0-9_\\-]+)\\.([A-Za-z][A-Za-z0-9_]*)\\s*=\\s*(.+?)\\s*$");
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    /**
     * One turn of building a workflow by conversation. The model sees the workflow, {@code context} (for example
     * each step's settings and the validator's problems), the conversation so far and the new message. It either
     * answers in plain text or proposes a change: the complete workflow as STEP/EDGE lines, and/or
     * {@code SET <stepId>.<setting> = <JSON value>} lines for settings. Settings of steps that keep their id and
     * type are preserved, as in {@link #refineDefinition}.
     *
     * @throws PlanningException without a chat client, or when the model's answer is empty
     */
    public Reply converse(FlowDefinition current, List<Turn> history, String message, String context,
                          PlannerOptions options) {
        if (current == null) throw new IllegalArgumentException("current definition is required");
        PlannerOptions opts = options != null ? options : PlannerOptions.defaults();
        if (chatClient == null) throw new PlanningException("No model is configured for planning.");
        String text = callModel(buildConversePrompt(current, history, message, context, opts), opts);
        if (text == null || text.isBlank()) throw new PlanningException("The model returned an empty answer.");

        Map<String, NodeDefinition> existing = new LinkedHashMap<>();
        current.getNodes().forEach(n -> existing.put(n.getId(), n));
        FlowPlan plan = parser.parse(text, current.getId(), message);
        List<String[]> sets = new java.util.ArrayList<>();
        for (String line : text.split("\\n")) {
            java.util.regex.Matcher m = SET_LINE.matcher(line);
            if (m.matches()) sets.add(new String[]{m.group(1), m.group(2), m.group(3)});
        }

        FlowDefinition proposed = null;
        if (!plan.getSteps().isEmpty()) {
            proposed = toDefinition(plan, opts, existing);
            copyHeader(current, proposed);
            proposed.getMetadata().put("startNodeId", proposed.getNodes().get(0).getId());
        } else if (!sets.isEmpty()) {
            proposed = copyOf(current);
        }
        List<String> notes = new java.util.ArrayList<>();
        if (proposed != null) {
            Map<String, NodeDefinition> byId = new LinkedHashMap<>();
            proposed.getNodes().forEach(n -> byId.put(n.getId(), n));
            for (String[] s : sets) {
                NodeDefinition n = byId.get(s[0]);
                if (n == null) {
                    notes.add("There is no step " + s[0] + " to set " + s[1] + " on.");
                } else {
                    n.getConfig().put(s[1], settingValue(s[2]));
                }
            }
        }
        String explanation = explanationOf(text);
        if (explanation.isBlank()) explanation = proposed != null ? "Updated the flow." : "";
        if (explanation.isBlank()) throw new PlanningException("The model returned an empty answer.");
        return new Reply(explanation, proposed == null ? null : new PlannedDefinition(proposed, PlanLayout.layered(proposed), explanation),
                List.copyOf(notes));
    }

    /** A JSON value as Java (string, number, boolean, list or map); anything else is taken as text. */
    static Object settingValue(String raw) {
        try {
            Object v = JSON.readValue(raw, Object.class);
            return v != null ? v : raw;
        } catch (Exception e) {
            return raw;
        }
    }

    private String buildConversePrompt(FlowDefinition current, List<Turn> history, String message, String context,
                                       PlannerOptions opts) {
        StringBuilder sb = new StringBuilder();
        sb.append("You help a person build a workflow in a visual designer. Current workflow:\n");
        int i = 1;
        for (NodeDefinition n : current.getNodes()) {
            sb.append("STEP ").append(i++).append(": ").append(n.getId()).append(" | ")
              .append(opts.unmapType(n.getType())).append(" | ")
              .append(String.valueOf(n.getConfig().getOrDefault("description", n.getName())));
            Object tool = n.getConfig().get("tool");
            if (tool != null) sb.append(" | tool: ").append(tool);
            sb.append('\n');
        }
        if (current.getNodes().isEmpty()) sb.append("(no steps yet)\n");
        i = 1;
        for (com.easyflow.serialization.EdgeDefinition e : current.getEdges()) {
            sb.append("EDGE ").append(i++).append(": ").append(e.getFrom()).append(" -> ")
              .append(e.getTo()).append(" | ").append(e.getAction()).append('\n');
        }
        if (context != null && !context.isBlank()) sb.append('\n').append(context.trim()).append('\n');
        appendNodeTypes(sb, opts);
        if (history != null && !history.isEmpty()) {
            sb.append("\nConversation so far:\n");
            for (Turn t : history) {
                sb.append("assistant".equalsIgnoreCase(t.role()) ? "Assistant: " : "Person: ")
                  .append(t.text() == null ? "" : t.text().trim()).append('\n');
            }
        }
        sb.append("\nPerson: ").append(message).append("\n\n");
        sb.append("""
                How to answer:
                - To answer a question or explain something, write plain sentences only. Do not output STEP, EDGE or SET lines.
                - To change which steps exist or how they connect, write one or two sentences about the change, then the COMPLETE \
                updated workflow as STEP and EDGE lines in the same format. Keep the ids of steps that stay; list the first step first.
                - To change settings of steps, add lines: SET <stepId>.<setting> = <JSON value>, for example \
                SET fetch_order.url = "https://api.example.com/orders/{{input.orderId}}". Use only settings the step type accepts.
                - Never write secret values; refer to secrets as {{secret:NAME}}.
                - Use action 'default' for plain sequencing; ApprovalGateNode routes on 'approved' / 'rejected'.
                """);
        return sb.toString();
    }

    /** Provider errors can quote part of an API key, and this text reaches end users. */
    /** How Spring AI reports a provider's refusal: the status, then the response body. */
    private static final java.util.regex.Pattern PROVIDER_ERROR = java.util.regex.Pattern.compile("(?s)^\\s*(\\d{3})\\s*-\\s*(\\{.*})\\s*$");

    static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String message = root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
        java.util.regex.Matcher http = PROVIDER_ERROR.matcher(message);
        if (http.matches()) {
            try {
                String said = JSON.readTree(http.group(2)).path("error").path("message").asText("");
                if (!said.isBlank()) message = said.strip() + " (HTTP " + http.group(1) + ")";
            } catch (Exception notJson) {
                // keep the provider's text as it is
            }
        }
        message = message.replaceAll("(sk-|sk-ant-|key-)[A-Za-z0-9_*\\-]{4,}", "[redacted]");
        return message.length() > 300 ? message.substring(0, 300) + "..." : message;
    }

    private void requireModelWhenStrict(PlannerOptions opts) {
        if (opts.strict() && chatClient == null) {
            throw new PlanningException("No model is configured for planning.");
        }
    }

    private String callModel(String prompt, PlannerOptions opts) {
        List<Message> messages = List.of(new UserMessage(prompt));
        try {
            StringBuilder out = new StringBuilder();
            StringBuilder pendingLine = new StringBuilder();
            chatClient.prompt().messages(messages).stream().content()
                    .doOnNext(chunk -> {
                        out.append(chunk);
                        forwardExplanation(pendingLine, chunk, opts);
                    })
                    .blockLast();
            forwardExplanation(pendingLine, "\n", opts);
            if (!out.isEmpty()) return out.toString().trim();
        } catch (Exception streamFailure) {
            log.debug("Streaming planner call failed; retrying without streaming", streamFailure);
        }
        try {
            String response = chatClient.prompt().messages(messages).call().content();
            if (response != null && !response.isBlank()) {
                String explanation = explanationOf(response);
                if (!explanation.isBlank()) opts.explanationListener().accept(explanation);
                return response.trim();
            }
            if (opts.strict()) throw new PlanningException("The model returned an empty answer.");
        } catch (PlanningException e) {
            throw e;
        } catch (Exception e) {
            if (opts.strict()) throw new PlanningException("The model call failed: " + rootMessage(e), e);
            log.warn("LLM planning failed; falling back to deterministic planning", e);
        }
        return null;
    }

    /** Forwards completed non-plan lines of a streamed response to the listener. */
    private static void forwardExplanation(StringBuilder pendingLine, String chunk, PlannerOptions opts) {
        pendingLine.append(chunk);
        int nl;
        while ((nl = pendingLine.indexOf("\n")) >= 0) {
            String line = pendingLine.substring(0, nl);
            pendingLine.delete(0, nl + 1);
            if (isExplanationLine(line)) opts.explanationListener().accept(line.trim() + "\n");
        }
    }

    private static boolean isExplanationLine(String line) {
        String t = line.trim();
        if (t.isEmpty()) return false;
        String upper = t.toUpperCase();
        return !(upper.startsWith("STEP ") || upper.startsWith("EDGE ") || upper.startsWith("GOAL:")
                || upper.startsWith("SET ") || t.startsWith("```"));
    }

    private static String explanationOf(String text) {
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\\n")) {
            if (isExplanationLine(line)) sb.append(line.trim()).append('\n');
        }
        return sb.toString().trim();
    }

    private static String describeSteps(FlowPlan plan) {
        StringBuilder sb = new StringBuilder("Planned ").append(plan.getSteps().size()).append(" steps: ");
        for (int i = 0; i < plan.getSteps().size(); i++) {
            PlanStep s = plan.getSteps().get(i);
            if (i > 0) sb.append(", then ");
            sb.append(s.getDescription() != null && !s.getDescription().isBlank()
                    ? lowerFirst(s.getDescription()) : s.getName());
        }
        return sb.append('.').toString();
    }

    private static String lowerFirst(String s) {
        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    private static String shortName(String goal) {
        if (goal == null || goal.isBlank()) return "Generated flow";
        String g = goal.trim();
        return g.length() <= 60 ? g : g.substring(0, 57).trim() + "...";
    }

    private FlowDefinition toDefinition(FlowPlan plan, PlannerOptions opts,
                                        Map<String, NodeDefinition> existing) {
        FlowDefinition def = new FlowDefinition();
        for (PlanStep step : plan.getSteps()) {
            String type = opts.mapType(step.getNodeType());
            NodeDefinition prior = existing.get(step.getId());
            NodeDefinition nd = new NodeDefinition(step.getId(), step.getName(), type);
            if (prior != null && type.equals(prior.getType())) {
                nd.setConfig(new LinkedHashMap<>(prior.getConfig()));
                if (prior.getName() != null) nd.setName(prior.getName());
            } else {
                if (step.getDescription() != null) nd.getConfig().put("description", step.getDescription());
                if (step.getToolName() != null) nd.getConfig().put("tool", step.getToolName());
            }
            def.addNode(nd);
        }
        java.util.Set<String> ids = new java.util.HashSet<>();
        def.getNodes().forEach(n -> ids.add(n.getId()));
        for (PlanEdge edge : plan.getEdges()) {
            if (ids.contains(edge.getFrom()) && ids.contains(edge.getTo())) {
                def.addEdge(new com.easyflow.serialization.EdgeDefinition(
                        edge.getFrom(), edge.getTo(), edge.getAction()));
            } else {
                log.warn("Dropping plan edge with unknown endpoint: {} -> {}", edge.getFrom(), edge.getTo());
            }
        }
        return def;
    }

    private String buildRefinePrompt(FlowDefinition current, String instruction, PlannerOptions opts) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are editing an existing workflow. Current workflow:\n");
        int i = 1;
        for (NodeDefinition n : current.getNodes()) {
            sb.append("STEP ").append(i++).append(": ").append(n.getId()).append(" | ")
              .append(opts.unmapType(n.getType())).append(" | ")
              .append(String.valueOf(n.getConfig().getOrDefault("description", n.getName())));
            Object tool = n.getConfig().get("tool");
            if (tool != null) sb.append(" | tool: ").append(tool);
            sb.append('\n');
        }
        i = 1;
        for (com.easyflow.serialization.EdgeDefinition e : current.getEdges()) {
            sb.append("EDGE ").append(i++).append(": ").append(e.getFrom()).append(" -> ")
              .append(e.getTo()).append(" | ").append(e.getAction()).append('\n');
        }
        sb.append("\nChange request: ").append(instruction).append("\n\n");
        sb.append("Start with one or two sentences explaining the change, then output the COMPLETE ");
        sb.append("updated workflow in exactly the same STEP/EDGE format. Keep the ids of unchanged steps.\n");
        appendNodeTypes(sb, opts);
        return sb.toString();
    }

    private void appendNodeTypes(StringBuilder sb, PlannerOptions opts) {
        sb.append("Node types:\n");
        opts.nodeTypes().forEach((type, desc) ->
                sb.append("- ").append(type).append(": ").append(desc).append('\n'));
        sb.append("Available tools: ")
          .append(toolRegistry.keySet().isEmpty() ? "none" : String.join(", ", toolRegistry.keySet()))
          .append('\n');
    }

    private String buildPlanningPrompt(String goal, PlannerOptions opts) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are a workflow planning assistant. Create an execution plan for this goal:\n");
        sb.append("GOAL: ").append(goal).append("\n\n");
        sb.append("Start with two or three sentences explaining your approach, then list the plan.\n");
        appendNodeTypes(sb, opts);
        sb.append("\nPlan format (one per line, ids are snake_case and unique):\n");
        sb.append("STEP <n>: <id> | <nodeType> | <description> [| tool: <toolName>]\n");
        sb.append("EDGE <n>: <fromId> -> <toId> | <action>\n");
        sb.append("Use action 'default' for plain sequencing; ApprovalGateNode routes on 'approved' / 'rejected'.\n");
        return sb.toString();
    }

    private static void copyHeader(FlowDefinition from, FlowDefinition to) {
        to.setId(from.getId());
        to.setName(from.getName());
        to.setDescription(from.getDescription());
        to.setMetadata(new LinkedHashMap<>(from.getMetadata()));
        if (!to.getNodes().isEmpty()) to.getMetadata().put("startNodeId", to.getNodes().get(0).getId());
    }

    private static FlowDefinition copyOf(FlowDefinition src) {
        FlowDefinition copy = new FlowDefinition();
        copyHeader(src, copy);
        for (NodeDefinition n : src.getNodes()) {
            NodeDefinition c = new NodeDefinition(n.getId(), n.getName(), n.getType());
            c.setConfig(new LinkedHashMap<>(n.getConfig()));
            copy.addNode(c);
        }
        for (com.easyflow.serialization.EdgeDefinition e : src.getEdges()) {
            copy.addEdge(new com.easyflow.serialization.EdgeDefinition(e.getFrom(), e.getTo(), e.getAction()));
        }
        copy.getMetadata().putAll(src.getMetadata());
        return copy;
    }

    /** Deterministic refine: insert an approval gate before the node the instruction names (or the last node). */
    private static String insertApprovalGate(FlowDefinition def, String instruction, PlannerOptions opts) {
        if (def.getNodes().isEmpty()) return "The flow has no steps to protect with an approval.";
        String lower = instruction.toLowerCase();
        NodeDefinition target = null;
        for (NodeDefinition n : def.getNodes()) {
            String id = n.getId().toLowerCase();
            String name = n.getName() != null ? n.getName().toLowerCase() : id;
            if (lower.contains(id) || lower.contains(name) || lower.contains(id.replace('_', ' '))) {
                target = n;
            }
        }
        if (target == null) target = def.getNodes().get(def.getNodes().size() - 1);

        String gateType = opts.mapType("ApprovalGateNode");
        String gateId = "approve_" + target.getId();
        int suffix = 2;
        java.util.Set<String> ids = new java.util.HashSet<>();
        def.getNodes().forEach(n -> ids.add(n.getId()));
        while (ids.contains(gateId)) gateId = "approve_" + target.getId() + "_" + suffix++;

        NodeDefinition gate = new NodeDefinition(gateId, "Approve " + target.getName(), gateType);
        gate.getConfig().put("description", "Human approval before " + target.getName());
        int targetIndex = def.getNodes().indexOf(target);
        def.getNodes().add(targetIndex, gate);

        for (com.easyflow.serialization.EdgeDefinition e : def.getEdges()) {
            if (e.getTo().equals(target.getId())) e.setTo(gateId);
        }
        def.addEdge(new com.easyflow.serialization.EdgeDefinition(gateId, target.getId(), "approved"));
        if (targetIndex == 0) def.getMetadata().put("startNodeId", gateId);
        return "Inserted an approval gate before " + target.getName() + ".";
    }

    /* ------------------------------------------------------------------ */
    /*  Private helpers                                                   */
    /* ------------------------------------------------------------------ */

    private String generatePlanText(String goal) {
        if (chatClient == null) {
            return buildTemplatePlan(goal);
        }

        try {
            String prompt = buildPlanningPrompt(goal);
            Message userMessage = new UserMessage(prompt);
            String response = chatClient.prompt().messages(List.of(userMessage)).call().content();
            if (response != null && !response.isBlank()) {
                return response.trim();
            }
        } catch (Exception e) {
            log.warn("LLM planning failed; falling back to template plan", e);
        }
        return buildTemplatePlan(goal);
    }

    private String buildPlanningPrompt(String goal) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are a workflow planning assistant. Create an execution plan for the following goal:\n");
        sb.append("GOAL: ").append(goal).append("\n\n");
        sb.append("Available tools: ")
                .append(toolRegistry.keySet().isEmpty() ? "none" : String.join(", ", toolRegistry.keySet()))
                .append("\n\n");
        sb.append("Output format:\n");
        sb.append("STEP <id>: <name> | <nodeType> | <description> [| tool: <toolName>]\n");
        sb.append("EDGE <id>: <fromId> -> <toId> | <action>\n\n");
        sb.append("Node types: AgentNode, ToolExecutorNode, ApprovalGateNode\n");
        sb.append("Example:\n");
        sb.append("STEP 1: plan_objectives | AgentNode | Define research objectives\n");
        sb.append("STEP 2: web_search | ToolExecutorNode | Search for data | tool: web_search\n");
        sb.append("EDGE 1: plan_objectives -> web_search | default\n");
        return sb.toString();
    }

    private String buildTemplatePlan(String goal) {
        StringBuilder sb = new StringBuilder();
        sb.append("GOAL: ").append(goal).append("\n");
        sb.append("STEP 1: plan_objectives | AgentNode | Define research objectives and scope\n");
        sb.append("STEP 2: web_search | ToolExecutorNode | Search for market data | tool: web_search\n");
        sb.append("STEP 3: analyze_competitors | ToolExecutorNode | Analyze competitor positioning | tool: analyze_competitors\n");
        sb.append("STEP 4: analyze_sentiment | ToolExecutorNode | Analyze customer sentiment | tool: analyze_sentiment\n");
        sb.append("STEP 5: write_report | AgentNode | Compile findings into final report\n");
        sb.append("EDGE 1: plan_objectives -> web_search | default\n");
        sb.append("EDGE 2: web_search -> analyze_competitors | default\n");
        sb.append("EDGE 3: analyze_competitors -> analyze_sentiment | default\n");
        sb.append("EDGE 4: analyze_sentiment -> write_report | default\n");
        return sb.toString();
    }

    private Node<?, ?> buildNode(PlanStep step) {
        String nodeType = step.getNodeType();
        return switch (nodeType) {
            case "AgentNode" -> new AgentNode(chatClient);
            case "ToolExecutorNode" -> new ToolExecutorNode();
            case "ApprovalGateNode" -> new ApprovalGateNode();
            default -> {
                log.warn("Unknown node type '{}'; defaulting to AgentNode", nodeType);
                yield new AgentNode(chatClient);
            }
        };
    }

    /**
     * Return value of {@link Planner#planFlow(String)}: an executable
     * {@link Flow} together with the {@link AgentContext} it was planned
     * against (pre-bound with the tools referenced by the plan).
     *
     * @param flow         the executable flow
     * @param plan         the parsed plan (steps, edges, metadata)
     * @param agentContext the agent context pre-populated with referenced tools
     */
    public record PlannedFlow(Flow flow, FlowPlan plan, AgentContext agentContext) {

        /**
         * Install the pre-bound {@link AgentContext} on the given shared
         * flow context and run the flow. Any existing {@code AgentContext}
         * on the shared context is overwritten.
         */
        public String run(FlowContext<?> shared) throws Exception {
            AgentContextAccess.set(shared, agentContext);
            return flow.run(shared);
        }
    }
}
