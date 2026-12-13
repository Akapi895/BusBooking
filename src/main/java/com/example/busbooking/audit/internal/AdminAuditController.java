package com.example.busbooking.audit.internal;

import com.example.busbooking.audit.api.AuditOutcome;
import com.example.busbooking.platform.api.PageQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@SecurityRequirement(name = "bearerAuth")
class AdminAuditController {
    private final AuditLogQuery query;

    AdminAuditController(AuditLogQuery query) {
        this.query = query;
    }

    @GetMapping("/api/admin/audit-logs")
    @Operation(summary = "Read audit events, newest first, with optional exact-match filters")
    public ResponseEntity<List<AuditLogQuery.Entry>> list(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) AuditOutcome outcome,
            @RequestParam(required = false) Long actorId,
            @RequestParam(required = false) String subjectType,
            @RequestParam(required = false) String subjectId,
            @RequestParam(required = false) String requestId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        var result = query.find(action, outcome, actorId, subjectType, subjectId, requestId, new PageQuery(page, size));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .headers(headers -> result.headers().forEach(headers::set)).body(result.items());
    }
}
