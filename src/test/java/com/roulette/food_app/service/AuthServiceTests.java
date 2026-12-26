package com.roulette.food_app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.roulette.food_app.entity.UserEntity;
import com.roulette.food_app.exception.EmailAlreadyExistsException;
import com.roulette.food_app.repository.UserRepository;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@ExtendWith(MockitoExtension.class)
class AuthServiceTests {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(
                userRepository, passwordEncoder, new BusinessMetrics(new SimpleMeterRegistry()));
    }

    @Test
    void signupStoresNormalizedEmailAndHashedPassword() {
        given(userRepository.findByEmail("priya@team42.com")).willReturn(Optional.empty());
        given(passwordEncoder.encode("Secret123")).willReturn("hashed");

        UserResult result = authService.signup(new SignupCmd(" Priya Nair ", "Priya@Team42.COM", "Secret123"));

        ArgumentCaptor<UserEntity> saved = ArgumentCaptor.forClass(UserEntity.class);
        verify(userRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo("Priya Nair");
        assertThat(saved.getValue().getEmail()).isEqualTo("priya@team42.com");
        assertThat(saved.getValue().getPasswordHash()).isEqualTo("hashed");
        assertThat(result.email()).isEqualTo("priya@team42.com");
    }

    @Test
    void signupRejectsRegisteredEmailInDifferentLetterCase() {
        given(userRepository.findByEmail("ben@team42.com"))
                .willReturn(Optional.of(new UserEntity("Ben", "ben@team42.com", "hashed")));

        assertThatThrownBy(() -> authService.signup(new SignupCmd("Impostor", "BEN@Team42.com", "Secret123")))
                .isInstanceOf(EmailAlreadyExistsException.class);

        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void signupLosingARaceForTheSameEmailIsRejectedAsDuplicate() {
        given(userRepository.findByEmail("ben@team42.com")).willReturn(Optional.empty());
        given(passwordEncoder.encode("Secret123")).willReturn("hashed");
        given(userRepository.saveAndFlush(any())).willThrow(new DataIntegrityViolationException("uk_app_user_email"));

        assertThatThrownBy(() -> authService.signup(new SignupCmd("Ben", "ben@team42.com", "Secret123")))
                .isInstanceOf(EmailAlreadyExistsException.class);
    }
}
