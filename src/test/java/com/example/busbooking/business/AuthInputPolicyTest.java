package com.example.busbooking.business;

import com.example.busbooking.identity.internal.application.AuthInputPolicy;
import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class AuthInputPolicyTest {
    @ParameterizedTest
    @ValueSource(strings = {"twelve chars", "lowercaseonly", "MậtKhẩuDàiHơn", "abcdefghijk😀", "1 2 3 4 5 6 7"})
    void acceptsAnyTwelveCharacterPasswordWithoutCompositionRules(String password) {
        assertThatCode(() -> AuthInputPolicy.registrationPassword(password)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"elevenchars", "Abcdefg!", "Abcdefghijk", "            ", ""})
    void rejectsPasswordsShorterThanTwelveCharacters(String password) {
        assertThatThrownBy(() -> AuthInputPolicy.registrationPassword(password))
                .isInstanceOf(InvalidAuthInputException.class);
    }

    @Test
    void registrationAndLoginEnforceTheirOwnPasswordBounds() {
        assertThatCode(() -> AuthInputPolicy.registrationPassword("A!" + "x".repeat(126))).doesNotThrowAnyException();
        assertThatThrownBy(() -> AuthInputPolicy.registrationPassword("A!" + "x".repeat(127)))
                .isInstanceOf(InvalidAuthInputException.class);
        assertThatThrownBy(() -> AuthInputPolicy.registrationPassword(null))
                .isInstanceOf(InvalidAuthInputException.class);
        // Existing short passwords still log in; the policy applies to new passwords only.
        assertThatCode(() -> AuthInputPolicy.loginPassword("matkhau123")).doesNotThrowAnyException();
    }

    @Test
    void rejectsCommonPasswordsRegardlessOfCaseButAcceptsOthers() {
        for (String common : new String[] {"Password1234", "QWERTY123456", "1q2w3e4r5t6y", "administrator", "matkhau123456"}) {
            assertThatThrownBy(() -> AuthInputPolicy.registrationPassword(common))
                    .isInstanceOf(InvalidAuthInputException.class).hasMessageContaining("too common");
        }
        assertThatCode(() -> AuthInputPolicy.registrationPassword("BusTrip2026 Ha Noi")).doesNotThrowAnyException();
    }
}
