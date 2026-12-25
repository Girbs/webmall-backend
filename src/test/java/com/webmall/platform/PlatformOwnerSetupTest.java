package com.webmall.platform;

import com.webmall.identity.repository.UserRepository;
import com.webmall.identity.service.PasswordScreening;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.Mockito.*;

class PlatformOwnerSetupTest {
    private final UserRepository users = mock(UserRepository.class);
    private final PasswordScreening screening = mock(PasswordScreening.class);
    private final MockEnvironment env = new MockEnvironment()
            .withProperty("WEBMALL_PLATFORM_OWNER_EMAIL", "owner@example.test")
            .withProperty("WEBMALL_PLATFORM_BOOTSTRAP_PASSWORD", "test bootstrap passphrase");
    private final PlatformOwnerSetup setup = new PlatformOwnerSetup(users, env, screening, mock(PasswordEncoder.class));

    @Test void existingAddressDoesNotStopStartupOrResetPassword() {
        when(users.existsByEmailIgnoreCase(anyString())).thenReturn(true);
        setup.run(null);
        verifyNoInteractions(screening);
        verify(users, never()).saveAndFlush(any());
    }

    @Test void screeningOutageSkipsCreationWithoutStoppingStartup() {
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE)).when(screening).verify(anyString());
        setup.run(null);
        verify(screening).verify(anyString());
        verify(users, never()).saveAndFlush(any());
    }

    @Test void overlappingConfigurationSkipsCreation() {
        env.setProperty("WEBMALL_PLATFORM_OWNER_ID", "7");
        setup.run(null);
        verifyNoInteractions(users, screening);
    }
}
