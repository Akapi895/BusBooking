package com.example.busbooking.business;

import com.example.busbooking.business.command.RegisterCommand;
import com.example.busbooking.business.port.repository.*;
import com.example.busbooking.business.port.security.PasswordHasher;
import com.example.busbooking.business.service.*;
import com.example.busbooking.domain.enums.*;
import com.example.busbooking.domain.exception.*;
import com.example.busbooking.domain.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class BootstrapAdminServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final RoleRepository roles = mock(RoleRepository.class);
    private final PasswordHasher passwords = mock(PasswordHasher.class);
    private final EmailVerificationService verification = mock(EmailVerificationService.class);
    private final BootstrapAdminService bootstrap = new BootstrapAdminService(users, roles, passwords, verification);
    private final RegisterCommand command = new RegisterCommand("Admin", "admin@example.com", "BusTrip2026!", "0901234567");

    @BeforeEach
    void setup() {
        when(roles.findByName(RoleName.ADMIN)).thenReturn(Optional.of(new Role(2L, RoleName.ADMIN)));
        when(passwords.hash("BusTrip2026!")).thenReturn("hash-fixture");
    }

    @Test
    void provisionsAnUnverifiedAdminAndRequiresOtp() {
        when(verification.register(any())).thenAnswer(call -> {
            User pending = call.getArgument(0);
            assertThat(pending.getRole().getName()).isEqualTo(RoleName.ADMIN);
            assertThat(pending.isEmailVerified()).isFalse();
            assertThat(pending.getPasswordHash()).isEqualTo("hash-fixture");
            return pending;
        });
        assertThat(bootstrap.bootstrap(command)).isEqualTo(BootstrapAdminService.Result.CREATED_VERIFICATION_SENT);
    }

    @Test
    void existingAdminIsNotResetReactivatedOrResent() {
        when(users.findByEmail(command.email())).thenReturn(Optional.of(account(RoleName.ADMIN)));
        assertThat(bootstrap.bootstrap(command)).isEqualTo(BootstrapAdminService.Result.ALREADY_PRESENT);
        verifyNoInteractions(verification, passwords);
    }

    @Test
    void existingUserCannotBePromotedOrReset() {
        when(users.findByEmail(command.email())).thenReturn(Optional.of(account(RoleName.USER)));
        assertThatThrownBy(() -> bootstrap.bootstrap(command)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(verification, passwords);
    }

    @Test
    void missingRoleOrInvalidInputFailsBeforeWriting() {
        when(roles.findByName(RoleName.ADMIN)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> bootstrap.bootstrap(command)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> bootstrap.bootstrap(new RegisterCommand("Admin", "bad", "short", "bad")))
                .isInstanceOf(InvalidAuthInputException.class);
        verifyNoInteractions(verification);
    }

    @Test
    void smtpFailureLeavesPendingAccountRecoverableThroughResend() {
        when(verification.register(any())).thenThrow(new EmailDeliveryException());
        assertThat(bootstrap.bootstrap(command)).isEqualTo(BootstrapAdminService.Result.CREATED_EMAIL_PENDING);
    }

    @Test
    void concurrentSameEmailAdminIsIdempotent() {
        when(users.findByEmail(command.email())).thenReturn(Optional.empty(), Optional.of(account(RoleName.ADMIN)));
        when(verification.register(any())).thenThrow(new DuplicateEmailException());
        assertThat(bootstrap.bootstrap(command)).isEqualTo(BootstrapAdminService.Result.ALREADY_PRESENT);
    }

    @Test
    void concurrentlyRegisteredUserIsNeverPromoted() {
        when(users.findByEmail(command.email())).thenReturn(Optional.empty(), Optional.of(account(RoleName.USER)));
        when(verification.register(any())).thenThrow(new DuplicateEmailException());
        assertThatThrownBy(() -> bootstrap.bootstrap(command)).isInstanceOf(IllegalStateException.class);
    }

    private User account(RoleName role) {
        return new User(1L, "Admin", command.email(), "old-hash", "0901234567", new Role(2L, role),
                UserStatus.INACTIVE, false, null, null);
    }
}
