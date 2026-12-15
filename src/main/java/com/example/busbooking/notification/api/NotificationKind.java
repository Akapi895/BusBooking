package com.example.busbooking.notification.api;

public enum NotificationKind {
    /** Email verification code for a newly registered or re-requested account. */
    VERIFY_EMAIL,
    /** Password reset code. */
    PASSWORD_RESET,
    /** Tells the owner of an existing account that someone tried to register with their email. */
    REGISTRATION_NOTICE,
    /** Tells a customer their trip was cancelled and a refund is owed. */
    TRIP_CANCELLED,
    /** Tells the account owner that a sign-in credential changed or was locked. */
    SECURITY_ALERT
}
