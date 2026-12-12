package com.example.busbooking.identity.api;

import java.util.Collection;
import java.util.Map;

public interface IdentityQueries {
    /** Email address for each known user ID, to notify customers; unknown IDs are left out. */
    Map<Long, String> contactEmails(Collection<Long> userIds);
}
