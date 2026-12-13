package com.example.busbooking.audit.internal;

import com.example.busbooking.audit.api.AuditOutcome;
import com.example.busbooking.platform.api.BusinessException;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
class AuditLogQuery {
    private final NamedParameterJdbcTemplate jdbc;

    AuditLogQuery(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Expose selected metadata only, never the raw payload.
    record Entry(UUID eventId, Instant occurredAt, String action, AuditOutcome outcome, Long actorId,
                 String subjectType, String subjectId, String requestId, String reason, String changeRef) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<Entry> find(String action, AuditOutcome outcome, Long actorId, String subjectType,
                                  String subjectId, String requestId, OffsetDateTime from, OffsetDateTime to,
                                  PageQuery page) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new BusinessException("The start time must be earlier than the end time");
        }
        var params = new HashMap<String, Object>();
        String where = " FROM audit.audit_log WHERE true"
                + filter(params, "action", action)
                + filter(params, "outcome", outcome == null ? null : outcome.name())
                + filter(params, "actor_id", actorId)
                + filter(params, "subject_type", subjectType)
                + filter(params, "subject_id", subjectId)
                + filter(params, "request_id", requestId);
        if (from != null) {
            where += " AND occurred_at >= :startTime";
            params.put("startTime", from);
        }
        if (to != null) {
            where += " AND occurred_at < :endTime";
            params.put("endTime", to);
        }
        long total = jdbc.queryForObject("SELECT count(*)" + where, params, Long.class);
        params.put("size", page.size());
        params.put("offset", page.page() * page.size());
        var entries = jdbc.query("""
                SELECT event_id, occurred_at, action, outcome, actor_id, subject_type, subject_id, request_id,
                       metadata->>'reason' AS reason, metadata->>'change_ref' AS change_ref
                """ + where + " ORDER BY occurred_at DESC, id DESC LIMIT :size OFFSET :offset",
                params, (rs, row) -> new Entry(rs.getObject("event_id", UUID.class),
                        rs.getTimestamp("occurred_at").toInstant(), rs.getString("action"),
                        AuditOutcome.valueOf(rs.getString("outcome")), rs.getObject("actor_id", Long.class),
                        rs.getString("subject_type"), rs.getString("subject_id"), rs.getString("request_id"),
                        rs.getString("reason"), rs.getString("change_ref")));
        return new PageResult<>(entries, page.page(), page.size(), total);
    }

    private static String filter(Map<String, Object> params, String column, Object value) {
        if (value == null) {
            return "";
        }
        params.put(column, value);
        return " AND " + column + " = :" + column;
    }
}
