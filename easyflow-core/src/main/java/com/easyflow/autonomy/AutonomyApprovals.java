package com.easyflow.autonomy;

import com.easyflow.core.FlowContext;

/**
 * Typed helpers for per-tool approval flags attached to a shared
 * {@link FlowContext}.
 *
 * <p>Before this class existed, callers (and the leave reference
 * deployment) stored approvals as raw string attributes:</p>
 * <pre>
 *   shared.setAttribute("easyflow.autonomy.approved." + toolName, true);
 * </pre>
 * <p>That string is still honoured so no caller breaks, but new code
 * should prefer the typed methods on this class. They keep the attribute
 * name in one place, reject blank tool names, and expose a reciprocal
 * {@link #revoke(FlowContext, String) revoke} that the legacy raw key
 * never had.</p>
 *
 * <p>The approvals are consulted by {@code ToolExecutorNode} whenever the
 * current {@link AutonomyPolicy} is {@link AutonomyPolicy.Level#ACT_WITH_APPROVAL}
 * and the requested tool is in the destructive list.</p>
 */
public final class AutonomyApprovals {

    /**
     * Prefix of the attribute slot per approved tool. Kept public so the
     * resume path in checkpoint-backed runtimes can scan for granted
     * approvals without this helper being on the classpath.
     */
    public static final String PREFIX = "easyflow.autonomy.approved.";

    private AutonomyApprovals() {}

    /**
     * Record an approval for {@code toolName} on {@code shared}.
     *
     * @throws IllegalArgumentException if {@code shared} is {@code null}
     *         or {@code toolName} is {@code null} / blank.
     */
    public static void grant(FlowContext<?> shared, String toolName) {
        require(shared, toolName);
        shared.setAttribute(key(toolName), Boolean.TRUE);
    }

    /**
     * Returns {@code true} when a prior {@link #grant(FlowContext, String)}
     * (or the legacy raw-string assignment) has recorded an approval for
     * {@code toolName}.
     */
    public static boolean isGranted(FlowContext<?> shared, String toolName) {
        if (shared == null || toolName == null || toolName.isBlank()) return false;
        Object v = shared.getAttribute(key(toolName));
        return Boolean.TRUE.equals(v);
    }

    /**
     * Remove a previously granted approval. Safe to call when none was
     * recorded.
     */
    public static void revoke(FlowContext<?> shared, String toolName) {
        require(shared, toolName);
        shared.removeAttribute(key(toolName));
    }

    /** The attribute slot used for the given tool. */
    public static String key(String toolName) {
        return PREFIX + toolName;
    }

    private static void require(FlowContext<?> shared, String toolName) {
        if (shared == null) {
            throw new IllegalArgumentException("shared FlowContext must not be null");
        }
        if (toolName == null || toolName.isBlank()) {
            throw new IllegalArgumentException("toolName must not be null or blank");
        }
    }
}
