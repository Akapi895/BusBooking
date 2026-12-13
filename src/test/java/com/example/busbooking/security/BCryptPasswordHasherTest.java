package com.example.busbooking.security;

import com.example.busbooking.identity.internal.security.BCryptPasswordHasher;
import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import com.example.busbooking.identity.internal.security.PasswordEncoderConfig;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BCryptPasswordHasherTest {
    private final BCryptPasswordHasher hasher = new BCryptPasswordHasher(
            new PasswordEncoderConfig().passwordEncoder());

    @Test
    void hashesWithRandomSaltAndVerifiesCorrectPassword() {
        String first = hasher.hash("Password!123");
        String second = hasher.hash("Password!123");
        assertThat(first).startsWith("$sha256-bcrypt$$2a$10$").isNotEqualTo(second).isNotEqualTo("Password!123");
        assertThat(hasher.matches("Password!123", first)).isTrue();
        assertThat(hasher.matches("Password!123", second)).isTrue();
        assertThat(hasher.matches("WrongPassword", first)).isFalse();
    }

    @Test
    void preservesWhitespaceAndCaseInPasswords() {
        String hash = hasher.hash(" Password!123 ");
        assertThat(hasher.matches(" Password!123 ", hash)).isTrue();
        assertThat(hasher.matches("Password!123", hash)).isFalse();
        assertThat(hasher.matches(" password!123 ", hash)).isFalse();
    }

    @Test
    void acceptsUpTo128UnicodeCharactersWithoutTruncation() {
        String longUnicode = "ắ".repeat(128);
        String hash = hasher.hash(longUnicode);
        assertThat(hasher.matches(longUnicode, hash)).isTrue();
        assertThat(hasher.matches("ắ".repeat(127) + "a", hash)).isFalse();
        assertThatThrownBy(() -> hasher.hash(longUnicode + "a"))
                .isInstanceOf(InvalidAuthInputException.class);
        assertThat(hasher.matches(longUnicode + "a", hash)).isFalse();
    }

    @Test
    void rejectsUnprefixedBcrypt() {
        String bcrypt = new PasswordEncoderConfig().passwordEncoder().encode("PlainPass123");
        assertThat(hasher.matches("PlainPass123", bcrypt)).isFalse();
        assertThat(hasher.matches("WrongPass123", bcrypt)).isFalse();
    }

    @Test
    void invalidHashesStillRunOneComparisonAndCanNeverAuthenticate() {
        var encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("dummy");
        when(encoder.matches(anyString(), eq("dummy"))).thenReturn(true);
        var passwords = new BCryptPasswordHasher(encoder);
        assertThat(passwords.matches("BusTrip2026!", null)).isFalse();
        assertThat(passwords.matches("BusTrip2026!", "unsupported")).isFalse();
        assertThat(passwords.matches("BusTrip2026!", "$sha256-bcrypt$broken")).isFalse();
        verify(encoder, times(3)).matches(anyString(), eq("dummy"));
        verify(encoder, times(1)).encode(anyString());
    }

    @Test
    void rejectsMissingPasswordsAndMalformedHashes() {
        assertThatThrownBy(() -> hasher.hash(null)).isInstanceOf(InvalidAuthInputException.class);
        assertThatThrownBy(() -> hasher.hash("")).isInstanceOf(InvalidAuthInputException.class);
        assertThat(hasher.matches(null, "invalid")).isFalse();
        assertThat(hasher.matches("Password!123", null)).isFalse();
        assertThat(hasher.matches("Password!123", "invalid")).isFalse();
    }
}
