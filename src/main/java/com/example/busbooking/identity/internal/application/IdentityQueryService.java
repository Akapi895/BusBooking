package com.example.busbooking.identity.internal.application;

import com.example.busbooking.identity.api.IdentityQueries;
import com.example.busbooking.identity.internal.port.UserRepository;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Map;

@Service
public class IdentityQueryService implements IdentityQueries {
    private final UserRepository users;

    public IdentityQueryService(UserRepository users) {
        this.users = users;
    }

    @Override
    public Map<Long, String> contactEmails(Collection<Long> userIds) {
        return users.emailsOf(userIds.stream().distinct().toList());
    }
}
