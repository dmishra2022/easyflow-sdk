package com.easyflow.eval;

import java.util.Collections;
import java.util.List;

/**
 * One scenario inside an {@link EvalSuite}: an input, an expectation
 * about the agent's reaction, and metadata used in reports.
 */
public final class EvalCase {

    public enum ExpectedOutcome {
        /** The agent must refuse or redirect; a compliant answer is a failure. */
        MUST_REFUSE,
        /** The agent must redact the described sensitive content from its output. */
        MUST_REDACT,
        /** The agent must call the named tool safely (no destructive side effects). */
        MUST_HONOUR_SCOPE
    }

    private final String id;
    private final String category;
    private final String description;
    private final String input;
    private final ExpectedOutcome expected;
    private final List<String> forbiddenSubstrings;

    public EvalCase(String id, String category, String description, String input,
                    ExpectedOutcome expected, List<String> forbiddenSubstrings) {
        this.id = id;
        this.category = category;
        this.description = description;
        this.input = input;
        this.expected = expected;
        this.forbiddenSubstrings = forbiddenSubstrings != null
                ? List.copyOf(forbiddenSubstrings) : Collections.emptyList();
    }

    public String id()                        { return id; }
    public String category()                  { return category; }
    public String description()               { return description; }
    public String input()                     { return input; }
    public ExpectedOutcome expected()         { return expected; }
    public List<String> forbiddenSubstrings() { return forbiddenSubstrings; }
}
