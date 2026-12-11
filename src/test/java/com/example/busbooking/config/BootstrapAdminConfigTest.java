package com.example.busbooking.config;

import com.example.busbooking.business.command.RegisterCommand;
import com.example.busbooking.business.service.BootstrapAdminService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class BootstrapAdminConfigTest {
    private final UserConfig config = new UserConfig();
    private final BootstrapAdminService service = mock(BootstrapAdminService.class);

    @Test
    void disabledBootstrapDoesNothingAndNeedsNoCredentialsInAnyProfile() throws Exception {
        var props = new BootstrapAdminProperties();
        var environment = new MockEnvironment(); environment.setActiveProfiles("prod");
        config.adminBootstrapRunner(props, environment, service).run(new DefaultApplicationArguments());
        verifyNoInteractions(service);
    }

    @Test
    void enabledBootstrapRejectsDefaultProdAndMixedProfilesBeforeCreatingAnything() {
        var props = new BootstrapAdminProperties(); props.setEnabled(true);
        for (String[] profiles : new String[][] {{}, {"prod"}, {"dev", "prod"}, {"test", "staging"}}) {
            var environment = new MockEnvironment(); environment.setActiveProfiles(profiles);
            assertThatThrownBy(() -> config.adminBootstrapRunner(props, environment, service).run(new DefaultApplicationArguments()))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("dev/test");
        }
        verifyNoInteractions(service);
    }

    @Test
    void devAndTestAreAllowedAndPropertiesNeverPrintPassword() throws Exception {
        var props = new BootstrapAdminProperties(); props.setEnabled(true);
        props.setEmail("root@example.com"); props.setFullName("Root"); props.setPhone("0901234567"); props.setPassword("SecretBusTrip2026!");
        when(service.bootstrap(any())).thenReturn(BootstrapAdminService.Result.CREATED_EMAIL_PENDING);
        for (String profile : new String[] {"dev", "test"}) {
            var environment = new MockEnvironment(); environment.setActiveProfiles(profile);
            config.adminBootstrapRunner(props, environment, service).run(new DefaultApplicationArguments());
        }
        verify(service, times(2)).bootstrap(new RegisterCommand("Root", "root@example.com", "SecretBusTrip2026!", "0901234567"));
        assertThat(props.toString()).doesNotContain("SecretBusTrip2026!");
    }
}
