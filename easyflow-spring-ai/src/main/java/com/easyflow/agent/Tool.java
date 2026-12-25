package com.easyflow.agent;

import com.easyflow.tool.ToolInvocationContext;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * A tool the agent may invoke.
 *
 * <p>Implementations provide a stable {@link #getName() name}, a short
 * {@link #getDescription() description} advertised to the LLM, and an
 * {@code execute} entry point that receives arguments parsed from the
 * LLM's tool call.</p>
 *
 * <p>Two execution overloads are provided:</p>
 * <ul>
 *   <li>{@link #execute(Map)} — the legacy, identity-free form. Still
 *       abstract so existing tools keep compiling.</li>
 *   <li>{@link #execute(Map, ToolInvocationContext)} — the preferred form.
 *       Receives the caller's identity, scopes, tenant and correlation.
 *       Defaults to delegating to {@link #execute(Map)}; identity-aware
 *       tools should override this method <em>and</em> have
 *       {@link #execute(Map)} delegate back to it with
 *       {@link ToolInvocationContext#empty()}.</li>
 * </ul>
 *
 * <p>{@code ToolExecutorNode} always calls the two-argument form, so new
 * tools can enforce least privilege by overriding only that overload and
 * declaring {@code execute(args)} as a one-line delegate.</p>
 *
 * <p>Optional: implementations may override {@link #argumentSchema()} to
 * publish a JSON Schema describing the arguments; the executor can then
 * validate the LLM's output before dispatching.</p>
 */
public interface Tool {

    String getName();

    String getDescription();

    /**
     * Identity-free execution entry point. Kept abstract to preserve
     * compile-time compatibility with every pre-0.2 tool.
     */
    String execute(Map<String, Object> arguments) throws Exception;

    /**
     * Preferred execution entry point. Receives the caller's
     * {@link ToolInvocationContext}; override this when the tool needs to
     * enforce scopes or thread an actor identity to the backend.
     *
     * <p>The default implementation delegates to {@link #execute(Map)} so
     * existing tools keep working untouched.</p>
     */
    default String execute(Map<String, Object> arguments,
                           ToolInvocationContext invocation) throws Exception {
        return execute(arguments);
    }

    /**
     * Optional JSON Schema (draft 2020-12) describing the shape of
     * {@code arguments}. When present, {@code ToolExecutorNode} validates
     * the LLM's parsed arguments before invocation and short-circuits
     * malformed calls with a {@code ToolExecutionException}.
     *
     * <p>Return {@code null} (the default) to opt out of validation.</p>
     */
    default String argumentSchema() {
        return null;
    }

    /**
     * Return {@code true} to refuse any invocation whose arguments carry
     * untrusted content, as marked by
     * {@code FlowContext#setAttributeUntrusted(...)} or by argument names
     * reported in {@link #untrustedAwareArguments()}. Default is
     * {@code false} (accept untrusted content).
     *
     * <p>Set this on tools that reach destructive external systems — a
     * payment gateway, a user-management API — so a prompt injection from
     * uploaded content cannot talk the agent into calling them with
     * attacker-controlled parameters.</p>
     */
    default boolean trustedOnly() {
        return false;
    }

    /**
     * Argument names that are allowed to receive untrusted values even
     * when {@link #trustedOnly()} is {@code true}. Return the names of
     * free-text / document / message fields where echoing untrusted
     * content is unavoidable and safe (e.g. a {@code "query"} field on
     * a search tool).
     */
    default List<String> untrustedAwareArguments() {
        return Collections.emptyList();
    }

    /**
     * Return {@code true} when this tool only reads data from the outside
     * world and has no observable side effects.
     *
     * <p>Consulted by {@code ToolExecutorNode} under
     * {@link com.easyflow.autonomy.AutonomyPolicy.Level#OBSERVE}: an
     * OBSERVE policy allows read-only tools (searches, lookups,
     * computations) and blocks everything else. At stricter levels the
     * flag is informational.</p>
     *
     * <p>Default is {@code false} to keep the burden of proof on the
     * tool author: if you are not sure, treat the tool as mutating.</p>
     */
    default boolean readOnly() {
        return false;
    }
}
