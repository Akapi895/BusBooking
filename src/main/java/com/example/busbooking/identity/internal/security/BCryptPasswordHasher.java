package com.example.busbooking.identity.internal.security;

import com.example.busbooking.identity.internal.application.AuthInputPolicy;
import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.regex.Pattern;

@Component
public class BCryptPasswordHasher implements PasswordHasher {
    private static final String PREHASH_PREFIX = "$sha256-bcrypt$";
    private static final Pattern BCRYPT_HASH = Pattern.compile("\\A\\$2[aby]\\$(0[4-9]|[12][0-9]|3[01])\\$[./A-Za-z0-9]{53}\\z");
    private final PasswordEncoder encoder;
    private final String dummyHash;

    public BCryptPasswordHasher(PasswordEncoder encoder) {
        this.encoder = encoder;
        this.dummyHash = encoder.encode(prehash("dummy-password-comparison-only"));
    }

    @Override
    public String hash(String rawPassword) {
        if (!validLength(rawPassword)) {
            throw new InvalidAuthInputException("password", "Password must contain 1 to 128 characters");
        }
        return PREHASH_PREFIX + encoder.encode(prehash(rawPassword));
    }

    @Override
    public boolean matches(String rawPassword, String passwordHash) {
        if (!validLength(rawPassword)) {
            return false;
        }
        String bcrypt = passwordHash != null && passwordHash.startsWith(PREHASH_PREFIX)
                ? passwordHash.substring(PREHASH_PREFIX.length()) : "";
        // Missing accounts and unsupported hashes must do the same work as a normal login.
        boolean supported = BCRYPT_HASH.matcher(bcrypt).matches();
        boolean matched = encoder.matches(prehash(rawPassword), supported ? bcrypt : dummyHash);
        return supported && matched;
    }

    private static String prehash(String rawPassword) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawPassword.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private boolean validLength(String value) {
        return value != null && !value.isEmpty()
                && value.codePointCount(0, value.length()) <= AuthInputPolicy.MAX_PASSWORD_CODE_POINTS;
    }
}
