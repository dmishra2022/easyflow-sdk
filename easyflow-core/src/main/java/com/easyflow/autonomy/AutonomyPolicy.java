package com.easyflow.autonomy;

import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;

import java.io.Serializable;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Declares how much autonomy an agent is allowed to exercise during a
 * flow run.
 *
 * <p>Four levels, from least to most autonomous:</p>
 * <ol>
 *   <li>{@link Level#OBSERVE} — the agent may call read-only tools; any
 *       mutation must go through an approval gate.</li>
 *   <li>{@link Level#SUGGEST} — the agent may draft actions (write to the
 *       conversation, update the flow context) but may not call any tool
 *       marked destructive.</li>
 *   <li>{@link Level#ACT_WITH_APPROVAL} — the agent may call any tool,
 *       but tools marked destructive require an explicit human approval
 *       before execution.</li>
 *   <li>{@link Level#FULL_AUTONOMY} — the agent may call any tool at any
 *       time; useful for background agents operating against trusted
 *       data stores.</li>
 * </ol>
 *
 * <p>The policy is stored on the shared {@link FlowContext} under
 * {@link #KEY} so sub-flows and skills see the same contract as the
 * outer flow. {@code ToolExecutorNode} consults it on every tool call.</p>
 */
public final class AutonomyPolicy implements Serializable {

    private static final long serialVersionUID = 1L;

    public enum Level { OBSERVE, SUGGEST, ACT_WITH_APPROVAL, FULL_AUTONOMY }

    public static final FlowContextKey<AutonomyPolicy> KEY =
            FlowContextKey.of("easyflow.autonomyPolicy");

    private final Level level;
    private final Set<String> destructiveTools;

    public AutonomyPolicy(Level level, Collection<String> destructiveTools) {
        this.level = level != null ? level : Level.ACT_WITH_APPROVAL;
        this.destructiveTools = destructiveTools != null
                ? Collections.unmodifiableSet(new LinkedHashSet<>(destructiveTools))
                : Collections.emptySet();
    }

    public static AutonomyPolicy observe() { return new AutonomyPolicy(Level.OBSERVE, null); }
    public static AutonomyPolicy suggest() { return new AutonomyPolicy(Level.SUGGEST, null); }
    public static AutonomyPolicy actWithApproval(Collection<String> destructive) {
        return new AutonomyPolicy(Level.ACT_WITH_APPROVAL, destructive);
    }
    public static AutonomyPolicy fullAutonomy() { return new AutonomyPolicy(Level.FULL_AUTONOMY, null); }

    public Level level()                    { return level; }
    public Set<String> destructiveTools()   { return destructiveTools; }

    public boolean isDestructive(String toolName) {
        return toolName != null && destructiveTools.contains(toolName);
    }

    /** Look up the current autonomy policy, or a default when none is set. */
    public static AutonomyPolicy current(FlowContext<?> shared) {
        AutonomyPolicy p = shared != null ? shared.get(KEY) : null;
        return p != null ? p : new AutonomyPolicy(Level.ACT_WITH_APPROVAL, null);
    }
}
