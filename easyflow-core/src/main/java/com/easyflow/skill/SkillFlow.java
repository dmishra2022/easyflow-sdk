package com.easyflow.skill;

import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.core.Node;
import com.easyflow.core.ScopedContexts;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A reusable sub-flow that runs with its own scoped {@link FlowContext},
 * importing only the attributes it declares and exporting only the
 * attributes it is allowed to write back onto the parent context.
 *
 * <p>SkillFlows are the compositional unit for cross-flow reuse: a
 * "lookup employee" skill, a "send email" skill, a "summarise document"
 * skill. Each skill carries an explicit contract of what it reads from
 * and writes to the parent context so composition stays auditable.</p>
 *
 * <p>Identity propagation: by default the skill inherits the parent
 * context's identity keys ({@link FlowContextKeys#TENANT_ID},
 * {@link FlowContextKeys#ACTOR_ID}, {@link FlowContextKeys#ACTOR_SCOPES},
 * {@link FlowContextKeys#CORRELATION_ID}, {@link FlowContextKeys#CASE_ID},
 * {@link FlowContextKeys#FLOW_ID}) so tool invocations inside the skill
 * see the same {@code ToolInvocationContext}. Callers can narrow the
 * scopes via {@link #setScopedActorScopes(List)}.</p>
 */
public class SkillFlow extends Node<FlowContext<?>, String> {

    private final Flow innerFlow;
    private final Set<FlowContextKey<?>> imports = new LinkedHashSet<>();
    private final Set<String> importsByName = new LinkedHashSet<>();
    private final Set<FlowContextKey<?>> exports = new LinkedHashSet<>();
    private final Set<String> exportsByName = new LinkedHashSet<>();
    private List<String> scopedActorScopes;

    public SkillFlow(String name, Flow innerFlow) {
        super(1, 0);
        this.innerFlow = innerFlow;
        setName(name);
    }

    public Flow getInnerFlow() { return innerFlow; }

    public SkillFlow importKey(FlowContextKey<?> key) {
        if (key != null) imports.add(key);
        return this;
    }

    public SkillFlow importAttribute(String name) {
        if (name != null) importsByName.add(name);
        return this;
    }

    public SkillFlow exportKey(FlowContextKey<?> key) {
        if (key != null) exports.add(key);
        return this;
    }

    public SkillFlow exportAttribute(String name) {
        if (name != null) exportsByName.add(name);
        return this;
    }

    public Set<FlowContextKey<?>> imports() { return Collections.unmodifiableSet(imports); }
    public Set<FlowContextKey<?>> exports() { return Collections.unmodifiableSet(exports); }

    public List<String> getScopedActorScopes() { return scopedActorScopes; }

    /**
     * Narrow the actor scopes seen inside the skill. If the parent context
     * also has {@link FlowContextKeys#ACTOR_SCOPES}, the effective scopes
     * are the <em>intersection</em> of the two lists, so skills can never
     * grant themselves more permission than the caller already had.
     */
    public SkillFlow setScopedActorScopes(List<String> scopedActorScopes) {
        this.scopedActorScopes = scopedActorScopes;
        return this;
    }

    @Override
    public FlowContext<?> prep(FlowContext<?> shared) {
        return buildChildContext(shared);
    }

    @Override
    public String exec(FlowContext<?> childContext) throws Exception {
        return innerFlow._run(childContext);
    }

    @Override
    public String post(FlowContext<?> shared, FlowContext<?> childContext, String execRes) {
        exportBack(shared, childContext);
        return execRes;
    }

    /**
     * Build a fresh FlowContext seeded with imports and identity.
     *
     * <p>The scoping logic (identity propagation, actor-scope
     * intersection, imports) lives in {@link ScopedContexts} so the
     * agent harness can share the same rules when spinning up sub-agents
     * via {@code asSkill}.</p>
     */
    protected FlowContext<?> buildChildContext(FlowContext<?> parent) {
        return ScopedContexts.child(parent, scopedActorScopes, imports, importsByName);
    }

    /** Copy declared exports from the child back onto the parent. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    protected void exportBack(FlowContext<?> parent, FlowContext<?> child) {
        if (parent == null || child == null) return;
        for (FlowContextKey<?> key : exports) {
            FlowContextKey raw = key;
            Object value = child.get(raw);
            if (value != null) parent.put(raw, value);
        }
        for (String name : exportsByName) {
            if (child.hasAttribute(name)) {
                Object v = child.getAttribute(name);
                if (child.isUntrusted(name)) parent.setAttributeUntrusted(name, v);
                else parent.setAttribute(name, v);
            }
        }
    }

    /** Collect the full import names (typed + by-name) for diagnostics. */
    public Collection<String> allImports() {
        Map<String, Object> names = new LinkedHashMap<>();
        for (FlowContextKey<?> k : imports) names.put(k.name(), null);
        for (String n : importsByName) names.put(n, null);
        return Collections.unmodifiableCollection(names.keySet());
    }

    /** Collect the full export names (typed + by-name) for diagnostics. */
    public Collection<String> allExports() {
        Map<String, Object> names = new LinkedHashMap<>();
        for (FlowContextKey<?> k : exports) names.put(k.name(), null);
        for (String n : exportsByName) names.put(n, null);
        return Collections.unmodifiableCollection(names.keySet());
    }
}
