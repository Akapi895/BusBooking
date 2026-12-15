package com.example.busbooking.notification.api;

/** Account changes the owner is told about, so a change they did not make is noticed. */
public enum SecurityAlert {
    PASSWORD_CHANGED,
    PASSWORD_RESET,
    TOTP_ENABLED,
    TOTP_LOCKED
}
