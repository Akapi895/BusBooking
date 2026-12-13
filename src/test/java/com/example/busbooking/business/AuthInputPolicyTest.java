package com.example.busbooking.business;

import com.example.busbooking.identity.internal.application.AuthInputPolicy;
import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class AuthInputPolicyTest {
    @ParameterizedTest
    @ValueSource(strings = {"Abcdefg!", "ABCDEFG!", "Abcdefg😀", "MậtKhẩu!", "Abcdefg^", "Abcdefg_"})
    void acceptsPasswordsMeetingAllThreeRequirements(String password) {
        assertThatCode(() -> AuthInputPolicy.registrationPassword(password)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Abcdef!", "abcdefg!", "Abcdefgh", "Abcdefg ", "đặtmậtkhẩu!", ""})
    void rejectsEachMissingRequirement(String password) {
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
        assertThatCode(() -> AuthInputPolicy.loginPassword("matkhau123")).doesNotThrowAnyException();
    }
    @Test
    void rejectsCommonPasswordsRegardlessOfCaseButAcceptsOthers() {
        for (String common : new String[] {"Password123", "PASSWORD1", "12345678", "qwerty123"}) {
            assertThatThrownBy(() -> AuthInputPolicy.registrationPassword(common))
                    .isInstanceOf(InvalidAuthInputException.class).hasMessageContaining("too common");
        }
        assertThatCode(() -> AuthInputPolicy.registrationPassword("BusTrip2026!")).doesNotThrowAnyException();
    }
}
