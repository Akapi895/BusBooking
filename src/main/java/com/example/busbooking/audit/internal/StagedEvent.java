package com.example.busbooking.audit.internal;

import java.time.Instant;
import java.util.UUID;

/** An audit event with the facts the recorder adds, as staged and as shipped. metadata is a JSON object. */
record StagedEvent(UUID eventId, Instant occurredAt, String action, String outcome, Long actorId,
                   String subjectType, String subjectId, String requestId, String metadata) { }
