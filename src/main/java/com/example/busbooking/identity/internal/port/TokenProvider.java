package com.example.busbooking.identity.internal.port;

import com.example.busbooking.identity.internal.application.IssuedToken;



public interface TokenProvider {
    IssuedToken issue(Long userId, int tokenVersion);

    default IssuedToken issue(Long userId) { return issue(userId, 0); }
}
