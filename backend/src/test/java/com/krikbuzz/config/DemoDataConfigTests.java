package com.krikbuzz.config;

import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import com.krikbuzz.entity.User;
import com.krikbuzz.repository.UserRepository;

class DemoDataConfigTests {

    @Test
    void demoAdminSeedingDoesNothingUnlessBothSettingsAreConfigured() {
        var users = mock(UserRepository.class);
        var passwords = mock(PasswordEncoder.class);
        var config = new DemoDataConfig(users, passwords);

        config.run(null);
        ReflectionTestUtils.setField(config, "adminEmail", " ");
        ReflectionTestUtils.setField(config, "adminPassword", "configured-only-with-email");
        config.run(null);
        ReflectionTestUtils.setField(config, "adminEmail", "admin@example.test");
        ReflectionTestUtils.setField(config, "adminPassword", " ");
        config.run(null);

        verifyNoInteractions(users, passwords);
    }

    @Test
    void demoAdminSeedingRunsWhenBothSettingsAreExplicitlyConfigured() {
        var users = mock(UserRepository.class);
        var passwords = mock(PasswordEncoder.class);
        var config = new DemoDataConfig(users, passwords);
        ReflectionTestUtils.setField(config, "adminEmail", "admin@example.test");
        ReflectionTestUtils.setField(config, "adminPassword", "test-only-password");
        when(users.findByEmailIgnoreCase("admin@example.test")).thenReturn(java.util.Optional.empty());
        when(passwords.encode("test-only-password")).thenReturn("test-only-hash");

        config.run(null);

        verify(passwords).encode("test-only-password");
        verify(users).save(any(User.class));
    }
}
