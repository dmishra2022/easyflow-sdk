package com.easyflow.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Helpers for building safe audit payload values.
 *
 * <p>Audit records are meant to be stored for compliance / forensics,
 * so sensitive content (prompts, LLM responses, tool arguments, tool
 * results) should be referenced by hash, not raw text. These helpers
 * centralise that convention so every emitter uses the same algorithm.</p>
 */
public final class AuditPayloads {
    private AuditPayloads() {}

    /**
     * Returns a short SHA-256 hex digest of {@code text}, or {@code null}
     * when {@code text} is {@code null}. The digest is prefixed with
     * {@code "sha256:"} and truncated to 16 hex chars for log density;
     * callers that need full fidelity should hash themselves.
     */
    public static String hash(String text) {
        if (text == null) return null;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("sha256:");
            int bytes = Math.min(8, digest.length);
            for (int i = 0; i < bytes; i++) {
                sb.append(String.format("%02x", digest[i] & 0xFF));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is mandated by the JRE; fall back to length instead of raw text.
            return "len:" + text.length();
        }
    }

    /** Short preview of {@code text} up to {@code max} chars, or {@code null}. */
    public static String preview(String text, int max) {
        if (text == null) return null;
        if (text.length() <= max) return text;
        return text.substring(0, Math.max(0, max)) + "...";
    }
}
