package com.enterprise.knowledgeassistant.user;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService userService;

    @Test
    void registrationNormalizesEmailHashesPasswordAndAssignsUserRole() {
        when(userRepository.existsByEmail("person@example.com")).thenReturn(false);
        when(passwordEncoder.encode("strong-password"))
                .thenReturn("$2a$10$test-password-hash");
        when(userRepository.saveAndFlush(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UserProfileResponse profile =
                userService.register(" Example Person ", " Person@Example.com ", "strong-password");

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(userCaptor.capture());
        User savedUser = userCaptor.getValue();
        assertThat(savedUser.getEmail()).isEqualTo("person@example.com");
        assertThat(savedUser.getPasswordHash()).isEqualTo("$2a$10$test-password-hash");
        assertThat(savedUser.getPasswordHash()).isNotEqualTo("strong-password");
        assertThat(savedUser.getRole()).isEqualTo(UserRole.USER);
        assertThat(savedUser.getDisplayName()).isEqualTo("Example Person");
        assertThat(profile.email()).isEqualTo("person@example.com");
    }

    @Test
    void duplicateEmailIsRejectedBeforePasswordIsEncoded() {
        when(userRepository.existsByEmail("person@example.com")).thenReturn(true);

        assertThatThrownBy(() ->
                userService.register("Person", "PERSON@example.com", "strong-password"))
                .isInstanceOf(DuplicateEmailException.class);

        verify(passwordEncoder, never()).encode(any());
        verify(userRepository, never()).saveAndFlush(any());
    }
}
