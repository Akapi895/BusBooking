package com.example.busbooking.audit.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * What happened, to what, with which result. Never carries personal data: no emails, names, phones, codes or
 * tokens; metadata is limited to short keys and values and rejects anything that looks like an email address.
 * The acting user, request ID, event ID and time are filled in by the recorder.
 *
 * @param actorId the acting user, or null to take it from the authenticated caller (null for jobs)
 */
public record AuditEvent(String action, AuditOutcome outcome, Long actorId, String subjectType, String subjectId,
                         Map<String, String> metadata) {
    private static final Pattern ACTION = Pattern.compile("[a-z][a-z0-9_.]{2,59}");
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]{0,39}");
    private static final Pattern EMAIL_LIKE = Pattern.compile("[^@\\s]+@[^@\\s]+");

    public AuditEvent {
        if (action == null || !ACTION.matcher(action).matches()) throw new IllegalArgumentException("Invalid audit action");
        Objects.requireNonNull(outcome, "outcome");
        if (subjectType != null && !KEY.matcher(subjectType).matches()) {
            throw new IllegalArgumentException("Invalid audit subject type");
        }
        if (subjectId != null && subjectId.length() > 64) throw new IllegalArgumentException("Audit subject ID too long");
        metadata = Map.copyOf(metadata);
        metadata.forEach((key, value) -> {
            if (!KEY.matcher(key).matches() || value == null || value.length() > 200
                    || EMAIL_LIKE.matcher(value).find()) {
                throw new IllegalArgumentException("Audit metadata must be short and free of personal data: " + key);
            }
        });
    }

    public static AuditEvent succeeded(String action, String subjectType, Object subjectId) {
        return new AuditEvent(action, AuditOutcome.SUCCEEDED, null, subjectType,
                subjectId == null ? null : subjectId.toString(), Map.of());
    }

    public static AuditEvent denied(String action, String subjectType, Object subjectId) {
        return new AuditEvent(action, AuditOutcome.DENIED, null, subjectType,
                subjectId == null ? null : subjectId.toString(), Map.of());
    }

    public static AuditEvent failed(String action, String subjectType, Object subjectId) {
        return new AuditEvent(action, AuditOutcome.FAILED, null, subjectType,
                subjectId == null ? null : subjectId.toString(), Map.of());
    }

    public AuditEvent by(Long actor) {
        return new AuditEvent(action, outcome, actor, subjectType, subjectId, metadata);
    }

    public AuditEvent with(String key, Object value) {
        var copy = new LinkedHashMap<>(metadata);
        copy.put(key, String.valueOf(value));
        return new AuditEvent(action, outcome, actorId, subjectType, subjectId, copy);
    }
}
