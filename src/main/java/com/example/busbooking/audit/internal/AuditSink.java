package com.example.busbooking.audit.internal;

import java.util.List;

/** Where audit events end up. Writing the same event twice must be harmless (retries resend whole batches). */
interface AuditSink {
    void write(List<StagedEvent> events);
}
