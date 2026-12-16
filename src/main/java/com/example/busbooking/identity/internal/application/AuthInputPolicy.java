package com.example.busbooking.identity.internal.application;

import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class AuthInputPolicy {
    // Deliberately a bounded ASCII email format for this application, not full RFC parsing.
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+(?:\\.[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+)*@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+");
    private static final Pattern PHONE = Pattern.compile("0(?:[35789][0-9]{8}|2[0-9]{9})");
    private static final Set<String> COMMON_PASSWORDS = loadCommonPasswords();

    private AuthInputPolicy() { }

    public static String email(String raw) {
        String email = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
        if (email.length() > 100 || !EMAIL.matcher(email).matches()
                || email.substring(0, email.indexOf('@')).length() > 64) {
            throw new InvalidAuthInputException("email", "A valid email of at most 100 characters is required");
        }
        return email;
    }

    public static String fullName(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isBlank() || name.length() > 100 || name.chars().anyMatch(Character::isISOControl)) {
            throw new InvalidAuthInputException("fullName", "Full name must contain 1 to 100 characters");
        }
        return name;
    }

    public static String phone(String raw) {
        String phone = raw == null ? "" : raw.strip();
        if (phone.startsWith("+84")) { phone = "0" + phone.substring(3); }
        if (!PHONE.matcher(phone).matches()) {
            throw new InvalidAuthInputException("phone", "A Vietnamese phone number is required");
        }
        return phone;
    }

    public static final int MAX_PASSWORD_CODE_POINTS = 128;

    public static final int MIN_PASSWORD_CODE_POINTS = 12;

    /**
     * Rules for a new password only (register, change, reset). Length and a blocklist, no composition rules;
     * existing passwords keep working because login only compares hashes.
     */
    public static void registrationPassword(String password) {
        if (password == null || password.isBlank()) {
            throw new InvalidAuthInputException("password", "Password requires 12 to 128 characters");
        }
        int length = password.codePointCount(0, password.length());
        if (length < MIN_PASSWORD_CODE_POINTS || length > MAX_PASSWORD_CODE_POINTS) {
            throw new InvalidAuthInputException("password", "Password requires 12 to 128 characters");
        }
        if (COMMON_PASSWORDS.contains(password.toLowerCase(Locale.ROOT))) {
            throw new InvalidAuthInputException("password", "Password is too common; choose a less predictable one");
        }
    }

    private static Set<String> loadCommonPasswords() {
        var stream = AuthInputPolicy.class.getResourceAsStream("/common-passwords.txt");
        if (stream == null) throw new IllegalStateException("common-passwords.txt is missing from the classpath");
        Set<String> passwords = new HashSet<>(16_384);
        try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (!line.isEmpty() && !line.startsWith("#")) passwords.add(line);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return Set.copyOf(passwords);
    }

    public static void loginPassword(String password) {
        if (password == null || password.isEmpty()
                || password.codePointCount(0, password.length()) > MAX_PASSWORD_CODE_POINTS) {
            throw new InvalidAuthInputException("password", "Password requires 1 to 128 characters");
        }
    }
}
