package com.example.busbooking.reservation.internal.booking;

import java.util.regex.Pattern;

/** Reservation owns the rules for the passenger written on a ticket; they match the account profile rules. */
final class PassengerDetailsPolicy {
    private static final Pattern PHONE = Pattern.compile("0(?:[35789][0-9]{8}|2[0-9]{9})");
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[!-~]{1,128}");

    private PassengerDetailsPolicy() { }

    static String fullName(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isBlank() || name.length() > 100 || name.chars().anyMatch(Character::isISOControl)) {
            throw new InvalidBookingInputException("fullName", "Full name must contain 1 to 100 characters");
        }
        return name;
    }

    static String phone(String raw) {
        String phone = raw == null ? "" : raw.strip();
        if (phone.startsWith("+84")) { phone = "0" + phone.substring(3); }
        if (!PHONE.matcher(phone).matches()) {
            throw new InvalidBookingInputException("phone", "A Vietnamese phone number is required");
        }
        return phone;
    }

    static void idempotencyKey(String key) {
        if (!IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw new InvalidBookingInputException("Idempotency-Key", "Use 1 to 128 visible ASCII characters");
        }
    }
}
