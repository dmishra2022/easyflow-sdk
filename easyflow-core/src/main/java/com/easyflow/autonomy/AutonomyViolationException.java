package com.easyflow.autonomy;

import com.easyflow.exception.EasyFlowException;

/**
 * Thrown when an operation is denied by the active {@link AutonomyPolicy},
 * for example a destructive tool call attempted under {@code OBSERVE}.
 */
public class AutonomyViolationException extends EasyFlowException {
    private static final long serialVersionUID = 1L;

    private final AutonomyPolicy.Level level;
    private final String toolName;

    public AutonomyViolationException(AutonomyPolicy.Level level, String toolName, String reason) {
        super("Autonomy level " + level + " denied tool '" + toolName + "': " + reason);
        this.level = level;
        this.toolName = toolName;
    }

    public AutonomyPolicy.Level getLevel() { return level; }
    public String getToolName()            { return toolName; }
}
