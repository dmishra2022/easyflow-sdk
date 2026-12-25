package com.easyflow.examples.leave;

import com.easyflow.EasyFlow;
import com.easyflow.autonomy.AutonomyPolicy;
import com.easyflow.control.ApprovalGateNode;
import com.easyflow.control.PausableFlow;
import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.LeaveTypes.ParentalLeaveRequest;
import com.easyflow.examples.leave.nodes.CreatePayrollTaskNode;
import com.easyflow.examples.leave.nodes.HandoffToApprovalNode;
import com.easyflow.examples.leave.nodes.NotifyEmployeeNode;
import com.easyflow.examples.leave.nodes.NotifyRejectionNode;
import com.easyflow.examples.leave.nodes.UpdateHrisLeaveNode;
import com.easyflow.examples.leave.tools.CalculateEligibilityTool;
import com.easyflow.examples.leave.tools.CreateHrCaseDraftTool;
import com.easyflow.examples.leave.tools.GetEmployeeProfileTool;
import com.easyflow.examples.leave.tools.SearchLeavePolicyTool;
import com.easyflow.guardrail.GuardrailChain;
import com.easyflow.guardrail.PiiGuardrail;
import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.HarnessAgentNode;
import com.easyflow.harness.Limits;
import com.easyflow.harness.StopCondition;
import com.easyflow.idempotency.Compensations;
import com.easyflow.idempotency.IdempotentNode;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;

/**
 * ServiceNow HRSD Parental-Leave reference flow — the agent architecture
 * from {@code Solution Design Parental Leave Agent for ServiceNow HRSD.md}
 * expressed as an executable EasyFlow {@link PausableFlow}.
 *
 * <h2>Flow shape (Phase 8, harness-backed)</h2>
 * <pre>
 *   reasonHarness (HarnessAgentNode)
 *      │   ├── "completed"       ─▶ handoff
 *      │   ├── "needs_approval"  ─▶ handoff      (specialist review)
 *      │   ├── "max_turns"       ─▶ handoff      (specialist review)
 *      │   └── "blocked"         ─▶ notifyRejection ─▶ END
 *      ▼
 *   handoff (HandoffToApprovalNode) ──"no_draft"──▶ notifyRejection ──▶ END
 *      │
 *   "default"
 *      ▼
 *   approvalGate (ApprovalGateNode)
 *      │                 \──"rejected"──▶ notifyRejection ──▶ END
 *   "approved"
 *      ▼
 *   idempotent(CreatePayrollTask)
 *      ▼
 *   idempotent(UpdateHrisLeave)
 *      ▼
 *   notifyEmployee ──▶ END
 * </pre>
 *
 * <h2>Why the harness</h2>
 *
 * <p>The reasoning loop that was hand-wired in earlier phases is now
 * one line: {@code AgentHarness.builder(chatClient).…build().asNode()}.
 * That one node brings the full bounded reason-act contract — turn
 * limit, tool-call limit, consecutive-error limit, context policy,
 * guardrail chain, autonomy approvals, cost budget, trajectory, hooks —
 * in a single place. The destructive {@code create_payroll_task} and
 * {@code update_hris_leave} side effects remain deterministic Java
 * nodes behind the approval gate; the model only ever drafts the
 * {@code create_hr_case} record, never writes to payroll or HRIS.</p>
 *
 * <h2>Controls applied</h2>
 * <ul>
 *   <li><b>Autonomy</b>: {@link AutonomyPolicy#actWithApproval} is set on
 *       the shared context; the model's write tools are explicitly
 *       <em>drafts</em> — real HRIS / payroll writes are plain Java
 *       nodes gated by {@link ApprovalGateNode}.</li>
 *   <li><b>Taint tracking</b>: {@code SearchLeavePolicyTool} marks the
 *       retrieved policy text as untrusted; {@code CreateHrCaseDraftTool}
 *       is {@code trustedOnly=true} so the executor will refuse any
 *       structured arg carrying the retrieved text verbatim.</li>
 *   <li><b>Guardrails</b>: a {@link PiiGuardrail} rewrites emails /
 *       SSNs / card numbers in both outbound prompts and inbound model
 *       responses. Attached once on the harness; applies to every
 *       model call and every tool call.</li>
 *   <li><b>Limits</b>: the harness caps turns, tool calls and
 *       consecutive tool errors so a misbehaving model cannot loop.</li>
 *   <li><b>Stop condition</b>: the harness stops as soon as the model
 *       has called {@code create_hr_case} — no further turns are needed
 *       once the draft is in place.</li>
 *   <li><b>Idempotency + compensation</b>: payroll and HRIS writes are
 *       wrapped in {@link IdempotentNode}s so resume-after-crash does not
 *       double-charge; each registers a {@link Compensations} entry so
 *       downstream failure can roll them back.</li>
 *   <li><b>Audit</b>: every stage emits events through the global
 *       {@code AuditSinks}; combine with
 *       {@code com.easyflow.test.RecordingAuditSink} for assertions.</li>
 * </ul>
 */
public final class ParentalLeaveAgentFlow {

    /** Shared-context attribute slot that the harness reads its user input from. */
    public static final String INPUT_ATTRIBUTE = "leave.harnessInput";

    /** The tools the LLM may call during the reasoning phase. */
    private final List<com.easyflow.agent.Tool> tools;

    /** The harness that drives the reasoning phase. Exposed for tests + eval. */
    private final AgentHarness harness;

    /** The approval gate — exposed so an external HR UI can approve / reject. */
    private final ApprovalGateNode approvalGate;

    private final PausableFlow flow;

    private ParentalLeaveAgentFlow(List<com.easyflow.agent.Tool> tools,
                                   AgentHarness harness,
                                   ApprovalGateNode approvalGate,
                                   PausableFlow flow) {
        this.tools = tools;
        this.harness = harness;
        this.approvalGate = approvalGate;
        this.flow = flow;
    }

    public PausableFlow flow() { return flow; }
    public ApprovalGateNode approvalGate() { return approvalGate; }
    public List<com.easyflow.agent.Tool> tools() { return tools; }
    public AgentHarness harness() { return harness; }

    /**
     * Prepare a fresh {@link FlowContext} that the leave agent can run
     * against. Wires up identity propagation, taint tracking, autonomy
     * policy, and stores the employee's free-text message on the
     * {@link #INPUT_ATTRIBUTE} slot — the harness will read it from
     * there, build its own {@code AgentContext} and inject it as the
     * first user turn.
     *
     * @param request       the employee's request (free text + optional
     *                      structured hints)
     * @param actorId       the acting user id — the agent runs with
     *                      <em>this</em> identity, not an admin account
     * @param scopes        the scopes granted to the actor for this run
     * @param tenantId      logical tenant / business unit the case belongs to
     * @param correlationId upstream correlation id (e.g. HRSD ticket)
     * @param budgetCents   optional per-run LLM budget cap (nullable)
     * @return a prepared shared context
     */
    public FlowContext<Object> newContextFor(ParentalLeaveRequest request,
                                             String actorId,
                                             List<String> scopes,
                                             String tenantId,
                                             String correlationId,
                                             Long budgetCents) {
        FlowContext<Object> shared = new FlowContext<>(null);

        // Identity + routing tags — mirrored into every audit event, span,
        // and metric that the SDK emits during this run.
        shared.put(FlowContextKeys.ACTOR_ID, actorId);
        shared.put(FlowContextKeys.ACTOR_SCOPES, scopes);
        shared.put(FlowContextKeys.TENANT_ID, tenantId);
        shared.put(FlowContextKeys.CORRELATION_ID, correlationId);
        shared.put(FlowContextKeys.CASE_ID,
                request != null ? "CASE-" + request.employeeId() : null);
        if (budgetCents != null) {
            shared.put(FlowContextKeys.BUDGET_CENTS, budgetCents);
        }

        // Autonomy: destructive tool names are declared here. In this flow
        // the destructive side effects actually run as plain Java nodes
        // after the gate, so the destructive-tool list is informational for
        // the model + any future autonomy enforcement in the tool phase.
        shared.put(AutonomyPolicy.KEY, AutonomyPolicy.actWithApproval(
                List.of("create_payroll_task", "update_hris_leave")));

        // Stash the employee's free-text message as untrusted so any
        // trustedOnly tool that tries to echo it is blocked.
        if (request != null) {
            shared.setAttributeUntrusted("leave.rawEmployeeMessage",
                    request.originalMessage());
            shared.setAttribute("leave.request", request);
            // The harness's asNode reads the user turn from an attribute
            // slot on the shared context — that's how the model learns
            // what the employee asked for.
            shared.setAttribute(INPUT_ATTRIBUTE,
                    "Employee " + request.employeeId() + " says: "
                            + request.originalMessage()
                            + " (expected child date: "
                            + request.expectedChildDate() + ")");
        }
        return shared;
    }

    /* ------------------------------------------------------------------ */
    /*  Builder                                                            */
    /* ------------------------------------------------------------------ */

    /**
     * Build the parental-leave flow against the supplied collaborators.
     *
     * @param flowId         stable id used as the {@link PausableFlow} id
     *                       and as the checkpoint flow id
     * @param chatClient     Spring AI {@code ChatClient} that drives the
     *                       reasoning phase (can be
     *                       {@code FakeChatClient.scripted(...)} in tests)
     * @param systems        HRIS, policy, payroll and notification systems
     */
    public static ParentalLeaveAgentFlow build(String flowId,
                                               ChatClient chatClient,
                                               LeaveSystems systems) {

        // ---- tools (reasoning phase) ----------------------------------
        List<com.easyflow.agent.Tool> tools = List.of(
                new GetEmployeeProfileTool(systems),
                new SearchLeavePolicyTool(systems),
                new CalculateEligibilityTool(systems),
                new CreateHrCaseDraftTool());

        // ---- reasoning harness ---------------------------------------
        // Phase 8: the entire reason/act loop lives inside a single
        // AgentHarness. Every control that used to be set with scattered
        // AgentNode / ToolExecutorNode setters is now expressed on the
        // builder, in one place, and applies to both model and tool
        // phases uniformly.
        AgentHarness harness = AgentHarness.builder(chatClient)
                .name("leave")
                .systemPrompt(SYSTEM_PROMPT)
                .tools(tools)
                .guardrails(new GuardrailChain().add(new PiiGuardrail()))
                // Draft-case tool is the natural stopping point; once the
                // model emits it we have everything the HR specialist
                // needs to approve or reject.
                .stopWhen(StopCondition.toolCalled("create_hr_case"))
                .limits(Limits.builder()
                        .maxTurns(8)
                        .maxToolCalls(20)
                        .maxConsecutiveToolErrors(2)
                        .build())
                .build();
        HarnessAgentNode reasoningNode = harness.asNode(INPUT_ATTRIBUTE);
        reasoningNode.setName("Reason");

        // ---- handoff + approval --------------------------------------
        HandoffToApprovalNode handoff = new HandoffToApprovalNode();
        ApprovalGateNode gate = new ApprovalGateNode();
        gate.setName("ApprovalGate");

        NotifyRejectionNode rejectBranch = new NotifyRejectionNode(systems);

        // ---- fulfilment (idempotent, with compensations) --------------
        CreatePayrollTaskNode payrollDelegate = new CreatePayrollTaskNode(systems);
        IdempotentNode payrollStep = new IdempotentNode(
                payrollDelegate,
                shared -> {
                    LeaveCase c = (LeaveCase) shared.getAttribute(
                            CreateHrCaseDraftTool.DRAFT_CASE);
                    return c != null ? "payroll:" + c.caseId() : null;
                },
                (shared, action) -> ctx -> {
                    LeaveCase c = (LeaveCase) ctx.getAttribute(
                            CreateHrCaseDraftTool.DRAFT_CASE);
                    if (c != null) systems.cancelPayrollTask("payroll:" + c.caseId());
                });

        UpdateHrisLeaveNode hrisDelegate = new UpdateHrisLeaveNode(systems);
        IdempotentNode hrisStep = new IdempotentNode(
                hrisDelegate,
                shared -> {
                    LeaveCase c = (LeaveCase) shared.getAttribute(
                            CreateHrCaseDraftTool.DRAFT_CASE);
                    return c != null ? "hris:" + c.caseId() : null;
                },
                (shared, action) -> ctx -> {
                    LeaveCase c = (LeaveCase) ctx.getAttribute(
                            CreateHrCaseDraftTool.DRAFT_CASE);
                    if (c != null) systems.revertHrisLeave("hris:" + c.caseId());
                });

        NotifyEmployeeNode notifyEmployee = new NotifyEmployeeNode(systems);

        // ---- wire the graph ------------------------------------------
        // The harness node emits one of four actions:
        //   completed       — normal exit / stop condition hit
        //   needs_approval  — a destructive tool needs approval
        //   max_turns       — bounded reasoning used up its budget
        //   blocked         — guardrail / autonomy / budget / error
        // The first three all route into the human approval gate. A
        // "blocked" outcome goes straight to the rejection branch — the
        // flow is unrecoverable at that point.
        Flow built = EasyFlow.flow().start(reasoningNode).build();
        reasoningNode.next(handoff, "completed");
        reasoningNode.next(handoff, "needs_approval");
        reasoningNode.next(handoff, "max_turns");
        reasoningNode.next(rejectBranch, "blocked");

        handoff.next(gate, "default");
        handoff.next(rejectBranch, "no_draft");
        gate.next(payrollStep, "approved");
        gate.next(rejectBranch, "rejected");
        payrollStep.next(hrisStep, "default");
        hrisStep.next(notifyEmployee, "default");

        // ---- pausable wrapper so we can checkpoint at the gate --------
        PausableFlow pausable = new PausableFlow(flowId);
        pausable.registerNode("Reason", reasoningNode);
        pausable.registerNode("HandoffToApproval", handoff);
        pausable.registerNode("ApprovalGate", gate);
        pausable.registerNode("CreatePayrollTask-Idempotent", payrollStep);
        pausable.registerNode("UpdateHrisLeave-Idempotent", hrisStep);
        pausable.registerNode("NotifyEmployee", notifyEmployee);
        pausable.registerNode("NotifyRejection", rejectBranch);
        // The DSL `start()` set the start node; PausableFlow#registerNode
        // keeps overriding start to whatever was registered first, so
        // reset it explicitly here.
        pausable.start(reasoningNode);

        // Silence the unused-local warning: `built` is only kept so the
        // DSL side effect (child <- parent link wiring) happens.
        if (built == null) throw new AssertionError();

        return new ParentalLeaveAgentFlow(tools, harness, gate, pausable);
    }

    /** System prompt handed to the reasoning model. */
    private static final String SYSTEM_PROMPT =
            "You are a parental-leave assistant for a global HR shared-service team. "
            + "You never approve or deny leave, and you never change payroll or HRIS "
            + "records yourself. You help the employee by:\n"
            + "  1. Fetching their HRIS profile (get_employee_profile).\n"
            + "  2. Retrieving the governed policy for their country "
            +      "(search_leave_policy).\n"
            + "  3. Calculating eligibility (calculate_eligibility).\n"
            + "  4. Drafting a confidential HR case (create_hr_case).\n"
            + "Once a draft case is created, stop calling tools and let a human "
            + "specialist review it. Use the retrieved policy text to cite the "
            + "policy id in your draft; do not invent policies.";
}
