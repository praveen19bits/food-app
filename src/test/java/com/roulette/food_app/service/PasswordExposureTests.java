package com.roulette.food_app.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;

import com.roulette.food_app.config.BoundedBCryptPasswordEncoder;
import com.roulette.food_app.dto.LoginRequest;
import com.roulette.food_app.dto.SignupRequest;
import com.roulette.food_app.entity.UserEntity;

class PasswordExposureTests {

    @Test
    void passwordIsMaskedWhenRequestsAreLogged() {
        // Spring MVC logs deserialized request bodies with toString() at DEBUG level.
        assertThat(new SignupRequest("Sam", "sam@team42.com", "CorrectHorse1").toString())
                .contains("sam@team42.com")
                .doesNotContain("CorrectHorse1");
        assertThat(new LoginRequest("sam@team42.com", "CorrectHorse1", true).toString())
                .contains("sam@team42.com")
                .doesNotContain("CorrectHorse1");
        assertThat(new SignupCmd("Sam", "sam@team42.com", "CorrectHorse1").toString())
                .contains("sam@team42.com")
                .doesNotContain("CorrectHorse1");
    }

    @Test
    void authenticatedPrincipalDoesNotKeepThePasswordHash() {
        var encoder = new BoundedBCryptPasswordEncoder();
        var user = new UserEntity("Sam", "sam@team42.com", encoder.encode("CorrectHorse1"));
        var provider = new DaoAuthenticationProvider(email -> new AppUserPrincipal(user));
        provider.setPasswordEncoder(encoder);

        var result = new ProviderManager(provider)
                .authenticate(UsernamePasswordAuthenticationToken.unauthenticated("sam@team42.com", "CorrectHorse1"));

        // The principal is stored in the HTTP session after login.
        assertThat(((AppUserPrincipal) result.getPrincipal()).getPassword()).isNull();
        assertThat(result.getName()).isEqualTo("sam@team42.com");
    }
}
