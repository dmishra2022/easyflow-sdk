package com.easyflow.examples.leave.tools;

import com.easyflow.agent.Tool;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.PolicyEntry;
import com.easyflow.tool.ToolInvocationContext;

import java.util.List;
import java.util.Map;

/**
 * Returns matching policy entries from the governed knowledge base.
 *
 * <p>The returned text is treated as <strong>untrusted</strong>: policy
 * articles can contain user-submitted edits or forwarded documents. The
 * tool therefore puts the aggregated body text onto the shared
 * {@link FlowContext} (via {@link Node#currentFlowContext()}) under a
 * well-known attribute key, marked untrusted, so that
 * {@code ToolExecutorNode}'s taint-tracking can prevent it from leaking
 * into a {@link Tool#trustedOnly() trustedOnly} write tool downstream.
 * The returned string itself is still handed back to the model so the
 * reasoning phase can cite it — only the <em>mutation surface</em> is
 * protected.</p>
 */
public final class SearchLeavePolicyTool implements Tool {

    /** Attribute slot where retrieved policy text is stored (marked untrusted). */
    public static final String RETRIEVED_POLICY_TEXT = "leave.retrievedPolicyText";

    private final LeaveSystems systems;

    public SearchLeavePolicyTool(LeaveSystems systems) {
        this.systems = systems;
    }

    @Override public String getName() { return "search_leave_policy"; }

    @Override public String getDescription() {
        return "Search governed parental-leave policy content. "
                + "Returns the matching policy ids and body text for a given country.";
    }

    @Override public String argumentSchema() {
        return "{\"type\":\"object\",\"properties\":{"
                + "\"country\":{\"type\":\"string\"},"
                + "\"employment_type\":{\"type\":\"string\"}},"
                + "\"required\":[\"country\"],\"additionalProperties\":false}";
    }

    @Override
    public String execute(Map<String, Object> arguments) throws Exception {
        return execute(arguments, ToolInvocationContext.empty());
    }

    @Override
    public String execute(Map<String, Object> arguments,
                          ToolInvocationContext invocation) throws Exception {
        String country = (String) arguments.get("country");
        String employmentType = (String) arguments.get("employment_type");
        if (country == null || country.isBlank()) {
            return "{\"error\":\"country is required\"}";
        }
        List<PolicyEntry> matches = systems.searchPolicies(country, employmentType);

        StringBuilder json = new StringBuilder("{\"matches\":[");
        StringBuilder taintedBody = new StringBuilder();
        for (int i = 0; i < matches.size(); i++) {
            PolicyEntry entry = matches.get(i);
            if (i > 0) json.append(',');
            json.append("{\"id\":\"").append(entry.id())
                    .append("\",\"body\":\"").append(escape(entry.bodyText()))
                    .append("\",\"entitlement_weeks\":").append(entry.entitlementWeeks())
                    .append('}');
            if (i > 0) taintedBody.append('\n');
            taintedBody.append(entry.bodyText());
        }
        json.append("]}");

        // Mark the aggregated retrieved text as untrusted on the shared context.
        FlowContext<?> shared = Node.currentFlowContext();
        if (shared != null) {
            shared.setAttributeUntrusted(RETRIEVED_POLICY_TEXT, taintedBody.toString());
        }

        return json.toString();
    }

    @Override
    public List<String> untrustedAwareArguments() {
        // The query terms may legitimately echo user wording.
        return List.of("country", "employment_type");
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
