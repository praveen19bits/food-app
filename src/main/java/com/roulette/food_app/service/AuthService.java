package com.roulette.food_app.service;

import java.util.Locale;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.roulette.food_app.entity.UserEntity;
import com.roulette.food_app.exception.EmailAlreadyExistsException;
import com.roulette.food_app.exception.ResourceNotFoundException;
import com.roulette.food_app.repository.UserRepository;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final BusinessMetrics metrics;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, BusinessMetrics metrics) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.metrics = metrics;
    }

    @Transactional
    public UserResult signup(SignupCmd cmd) {
        String email = normalizeEmail(cmd.email());
        if (userRepository.findByEmail(email).isPresent()) {
            throw new EmailAlreadyExistsException(email);
        }
        UserEntity user = new UserEntity(cmd.name().trim(), email, passwordEncoder.encode(cmd.password()));
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new EmailAlreadyExistsException(email);
        }
        metrics.signedUp();
        return toResult(user);
    }

    @Transactional(readOnly = true)
    public UserResult getByEmail(String email) {
        UserEntity user = userRepository
                .findByEmail(normalizeEmail(email))
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return toResult(user);
    }

    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private UserResult toResult(UserEntity user) {
        return new UserResult(user.getId(), user.getName(), user.getEmail());
    }
}
